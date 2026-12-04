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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * STEP 3 — A toolbox.
 *
 * NEW IDEAS:
 *  1. A tool REGISTRY: tool name -> Java function. Adding a tool = one line.
 *  2. Four tools: list_files, read_file, write_file, run_command.
 *  3. A SAFETY layer: the model can only touch the workspace folder,
 *     and only run allow-listed commands.
 *
 * Notice: after each tool call, YOU press Enter to let the model continue.
 * In other words: right now, YOU are the loop. Step 4 replaces you with a while loop.
 *
 * Run:  java -cp "lib/*" Step3Tools.java
 * Try:  "Run java BankAccount.java and tell me which tests fail"
 */
public class Step3Tools {

    static final String OLLAMA = System.getenv().getOrDefault("OLLAMA_URL", "http://localhost:11434");
    static final String MODEL  = System.getenv().getOrDefault("OLLAMA_MODEL", "qwen3.5:9b");
    static final ObjectMapper JSON = new ObjectMapper();
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final Path WORKSPACE = Path.of("workspace").toAbsolutePath().normalize();

    // ---------- 1. The tool registry ----------
    interface Tool { String run(JsonNode args) throws Exception; }

    static final Map<String, Tool> REGISTRY = Map.of(
            "list_files",  Step3Tools::listFiles,
            "read_file",   Step3Tools::readFile,
            "write_file",  Step3Tools::writeFile,
            "run_command", Step3Tools::runCommand);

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

    // ---------- 2. The tool implementations ----------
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

    // ---------- 3. The safety layer ----------
    static Path safePath(String path) {
        Path resolved = WORKSPACE.resolve(path.isBlank() ? "." : path).normalize();
        if (!resolved.startsWith(WORKSPACE))
            throw new SecurityException("Access denied: '" + path + "' is outside the workspace");
        return resolved;
    }

    // ---------- The chat (you are the loop!) ----------
    public static void main(String[] args) throws Exception {
        List<Object> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content",
                "You are a coding assistant working in a workspace folder. Use the tools to look at "
                + "files, change them and run commands. When you write a file, always write the "
                + "COMPLETE file. Keep answers short."));

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        System.out.println("Chatting with " + MODEL + " + 4 tools (type 'exit' to quit)\n");

        while (true) {
            System.out.print("\u001B[36myou> \u001B[0m");
            String line = in.readLine();
            if (line == null || line.equalsIgnoreCase("exit")) break;
            if (!line.isBlank()) messages.add(Map.of("role", "user", "content", line));

            JsonNode reply = chat(messages);
            messages.add(reply);
            if (!reply.path("content").asText().isBlank())
                System.out.println("\u001B[32mbot> \u001B[0m" + reply.path("content").asText());

            JsonNode toolCalls = reply.path("tool_calls");
            if (toolCalls.isArray() && !toolCalls.isEmpty()) {
                for (JsonNode call : toolCalls) messages.add(execute(call));
                System.out.println("\u001B[90m(press Enter to let the model continue, or type a message)\u001B[0m");
            }
            System.out.println();
        }
    }

    static Map<String, Object> execute(JsonNode call) {
        String name = call.at("/function/name").asText();
        JsonNode arguments = call.at("/function/arguments");
        System.out.println("\u001B[33m🔧 " + name + " " + truncate(arguments.toString(), 120) + "\u001B[0m");
        String result;
        try {
            Tool tool = REGISTRY.get(name);
            result = tool == null ? "ERROR: unknown tool " + name : tool.run(arguments);
        } catch (Exception e) {
            result = "ERROR: " + e.getMessage();
        }
        System.out.println("\u001B[90m   ↳ " + truncate(result.replace("\n", " ⏎ "), 150) + "\u001B[0m");
        return Map.of("role", "tool", "tool_name", name, "content", result);
    }

    // ---------- Helpers ----------
    static JsonNode chat(List<Object> messages) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", MODEL);
        body.put("messages", messages);
        body.put("tools", TOOLS);
        body.put("stream", false);
        body.put("think", false);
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

    static Map<String, Object> tool(String name, String description,
                                    Map<String, Object> properties, List<String> required) {
        return Map.of("type", "function", "function", Map.of(
                "name", name, "description", description,
                "parameters", Map.of("type", "object", "properties", properties, "required", required)));
    }

    static Map<String, Object> param(String description) {
        return Map.of("type", "string", "description", description);
    }

    static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "… (" + (s.length() - max) + " more chars)";
    }
}
