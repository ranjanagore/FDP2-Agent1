import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * STEP 4 — The autonomous agent.
 *
 *          AGENT = LLM + TOOLS + LOOP
 *
 * NEW IDEAS:
 *  1. The while loop replaces YOU: we keep calling the model until it stops asking for tools.
 *  2. A goal instead of a chat: the agent works on its own until the job is done.
 *  3. Guard rails: a step limit, and a human "y/N" before writing files or running commands.
 *
 * Run:  java -cp "lib/*" Step4Agent.java                 (asks before risky actions)
 *       java -cp "lib/*" Step4Agent.java --auto          (no questions asked)
 *       java -cp "lib/*" Step4Agent.java "your own goal"
 */
public class Step4Agent {

    static final String OLLAMA = System.getenv().getOrDefault("OLLAMA_URL", "http://localhost:11434");
    static final String MODEL  = System.getenv().getOrDefault("OLLAMA_MODEL", "qwen3.5:9b");
    static final boolean THINK = Boolean.parseBoolean(System.getenv().getOrDefault("THINK", "false"));
    static final int MAX_STEPS = 20;
    static final ObjectMapper JSON = new ObjectMapper();
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final Path WORKSPACE = Path.of("workspace").toAbsolutePath().normalize();
    static final BufferedReader STDIN = new BufferedReader(new InputStreamReader(System.in));
    static boolean auto = false;

    static final String SYSTEM_PROMPT = """
            You are an autonomous Java coding agent working inside a workspace folder.
            Work step by step using the tools:
              1. Run the program to see what fails.
              2. Read the relevant file.
              3. Fix the code with write_file. Always write the COMPLETE file.
              4. Run the program again. Repeat until everything passes.
            Rules:
              - Never change or remove the tests in main(). Fix the code that is being tested.
              - Before each tool call, explain your next step in one short sentence.
              - Finish only when all tests pass. Then summarise each bug and its fix in a few bullet points.
            """;

    static final String DEFAULT_GOAL =
            "The tests in BankAccount.java are failing. Run them with 'java BankAccount.java', "
            + "find the bugs, fix them, and re-run until all tests pass.";

    // ==================== THE AGENT LOOP ====================
    public static void main(String[] args) throws Exception {
        List<String> argList = new ArrayList<>(Arrays.asList(args));
        auto = argList.remove("--auto");
        String goal = argList.isEmpty() ? DEFAULT_GOAL : String.join(" ", argList);

        List<Object> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM_PROMPT));
        messages.add(Map.of("role", "user", "content", goal));

        System.out.println(BOLD + "🎯 Goal: " + RESET + goal);
        System.out.println(GREY + "   model=" + MODEL + "  think=" + THINK + "  auto=" + auto + RESET + "\n");
        long start = System.currentTimeMillis();

        for (int step = 1; step <= MAX_STEPS; step++) {
            System.out.println(BLUE + "── step " + step + " ──" + RESET);
            JsonNode reply = chat(messages);                        // 1. THINK
            messages.add(reply);

            String thinking = reply.path("thinking").asText("");
            if (!thinking.isBlank()) System.out.println(GREY + "💭 " + truncate(oneLine(thinking), 300) + RESET);
            String text = reply.path("content").asText("");
            if (!text.isBlank()) System.out.println("🤖 " + text.strip());

            JsonNode toolCalls = reply.path("tool_calls");
            if (!toolCalls.isArray() || toolCalls.isEmpty()) {      // no more tool calls = done
                System.out.printf("%n%s✅ Agent finished in %d steps (%.0f s)%s%n",
                        GREEN, step, (System.currentTimeMillis() - start) / 1000.0, RESET);
                return;
            }
            for (JsonNode call : toolCalls) messages.add(execute(call));   // 2. ACT
            System.out.println();                                          // 3. LOOP
        }
        System.out.println(RED + "⛔ Stopped: reached the limit of " + MAX_STEPS + " steps." + RESET);
    }

    // ==================== TOOLS (same as Step 3) ====================
    interface Tool { String run(JsonNode args) throws Exception; }

    static final Map<String, Tool> REGISTRY = Map.of(
            "list_files",  Step4Agent::listFiles,
            "read_file",   Step4Agent::readFile,
            "write_file",  Step4Agent::writeFile,
            "run_command", Step4Agent::runCommand);

    static final List<Object> TOOLS = List.of(
            tool("list_files", "List files in a folder of the workspace",
                    Map.of("dir", param("Folder, use '.' for the workspace root")), List.of()),
            tool("read_file", "Read a text file from the workspace",
                    Map.of("path", param("File path, e.g. BankAccount.java")), List.of("path")),
            tool("write_file", "Create or overwrite a file in the workspace with the COMPLETE new content",
                    Map.of("path", param("File path"), "content", param("The full file content")),
                    List.of("path", "content")),
            tool("run_command", "Run a shell command in the workspace. Allowed: java, ls, cat",
                    Map.of("command", param("e.g. java BankAccount.java")), List.of("command")));

    static Map<String, Object> execute(JsonNode call) {
        String name = call.at("/function/name").asText();
        JsonNode arguments = call.at("/function/arguments");
        System.out.println(YELLOW + "🔧 " + name + " " + describe(name, arguments) + RESET);
        String result;
        try {
            Tool tool = REGISTRY.get(name);
            if (tool == null) result = "ERROR: unknown tool " + name;
            else if (!approved(name, arguments)) result = "The user denied this action. Try something else or stop.";
            else result = tool.run(arguments);
        } catch (Exception e) {
            result = "ERROR: " + e.getMessage();
        }
        System.out.println(GREY + "   ↳ " + truncate(oneLine(result), 160) + RESET);
        return Map.of("role", "tool", "tool_name", name, "content", result);
    }

    static String listFiles(JsonNode a) throws Exception {
        Path dir = safePath(a.path("dir").asText("."));
        try (var files = Files.list(dir)) {
            return files.map(f -> WORKSPACE.relativize(f) + (Files.isDirectory(f) ? "/" : ""))
                        .sorted().collect(Collectors.joining("\n"));
        }
    }

    static String readFile(JsonNode a) throws Exception {
        return Files.readString(safePath(a.path("path").asText()));
    }

    static String writeFile(JsonNode a) throws Exception {
        Path file = safePath(a.path("path").asText());
        Files.writeString(file, a.path("content").asText());
        return "Wrote " + WORKSPACE.relativize(file);
    }

    static final Set<String> ALLOWED_COMMANDS = Set.of("java", "ls", "cat");

    static String runCommand(JsonNode a) throws Exception {
        List<String> parts = List.of(a.path("command").asText().trim().split("\\s+"));
        if (!ALLOWED_COMMANDS.contains(parts.get(0)))
            return "ERROR: command not allowed. Allowed commands: " + ALLOWED_COMMANDS;
        for (String arg : parts)
            if (arg.contains("..") || arg.startsWith("/") || arg.startsWith("~"))
                return "ERROR: arguments must stay inside the workspace";

        File output = File.createTempFile("agent", ".out");
        Process p = new ProcessBuilder(parts).directory(WORKSPACE.toFile())
                .redirectErrorStream(true).redirectOutput(output).start();
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            return "ERROR: command timed out after 30 seconds";
        }
        String text = Files.readString(output.toPath());
        output.delete();
        return "exit code " + p.exitValue() + "\n" + truncate(text, 4000);
    }

    static Path safePath(String path) {
        Path resolved = WORKSPACE.resolve(path.isBlank() ? "." : path).normalize();
        if (!resolved.startsWith(WORKSPACE))
            throw new SecurityException("Access denied: '" + path + "' is outside the workspace");
        return resolved;
    }

    // ==================== GUARD RAILS ====================
    /** Asks the human before anything that changes files or runs programs. */
    static boolean approved(String name, JsonNode a) throws Exception {
        if (auto || name.equals("read_file") || name.equals("list_files")) return true;
        if (name.equals("write_file")) showDiff(a.path("path").asText(), a.path("content").asText());
        System.out.print(BOLD + "   Allow " + name + "? [y/N] " + RESET);
        String answer = STDIN.readLine();
        return answer != null && answer.trim().equalsIgnoreCase("y");
    }

    /** A tiny line diff so the human can see what the agent wants to change. */
    static void showDiff(String path, String newContent) {
        try {
            Path file = safePath(path);
            List<String> oldLines = Files.exists(file) ? Files.readAllLines(file) : List.of();
            List<String> newLines = newContent.lines().toList();
            oldLines.stream().filter(l -> !newLines.contains(l)).filter(l -> !l.isBlank())
                    .forEach(l -> System.out.println(RED + "   - " + l.strip() + RESET));
            newLines.stream().filter(l -> !oldLines.contains(l)).filter(l -> !l.isBlank())
                    .forEach(l -> System.out.println(GREEN + "   + " + l.strip() + RESET));
        } catch (Exception e) {
            System.out.println(RED + "   (cannot show diff: " + e.getMessage() + ")" + RESET);
        }
    }

    // ==================== LLM CALL ====================
    static JsonNode chat(List<Object> messages) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", MODEL);
        body.put("messages", messages);
        body.put("tools", TOOLS);
        body.put("stream", false);
        body.put("think", THINK);
        body.put("keep_alive", "30m");
        body.put("options", Map.of("temperature", 0.2, "num_ctx", 16384));

        HttpRequest request = HttpRequest.newBuilder(URI.create(OLLAMA + "/api/chat"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                .build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new RuntimeException("Ollama error " + response.statusCode() + ": " + response.body());
        return JSON.readTree(response.body()).get("message");
    }

    // ==================== HELPERS ====================
    static Map<String, Object> tool(String name, String description,
                                    Map<String, Object> properties, List<String> required) {
        return Map.of("type", "function", "function", Map.of(
                "name", name, "description", description,
                "parameters", Map.of("type", "object", "properties", properties, "required", required)));
    }

    static Map<String, Object> param(String description) {
        return Map.of("type", "string", "description", description);
    }

    static String describe(String name, JsonNode a) {
        return switch (name) {
            case "write_file"  -> a.path("path").asText() + " (" + a.path("content").asText().lines().count() + " lines)";
            case "run_command" -> "$ " + a.path("command").asText();
            case "read_file"   -> a.path("path").asText();
            default            -> a.toString();
        };
    }

    static String oneLine(String s) { return s.strip().replace("\n", " ⏎ "); }

    static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "… (" + (s.length() - max) + " more chars)";
    }

    static final String RESET = "\u001B[0m", BOLD = "\u001B[1m", GREY = "\u001B[90m", RED = "\u001B[31m",
            GREEN = "\u001B[32m", YELLOW = "\u001B[33m", BLUE = "\u001B[34m";
}
