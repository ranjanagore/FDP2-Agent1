import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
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

/**
 * STEP 2 — The first tool.
 *
 * NEW IDEA: we DESCRIBE a Java method to the model (name + JSON schema).
 * The model cannot run code — but it can ASK us to run it ("tool call").
 * We run it, send back the result, and the model continues.
 *
 * The model DECIDES when to use the tool. Try:
 *   "What does BankAccount.java do?"   -> calls read_file
 *   "What is 2 + 2?"                   -> answers directly
 *
 * Run:  java -cp "lib/*" Step2FirstTool.java
 */
public class Step2FirstTool {

    static final String OLLAMA = System.getenv().getOrDefault("OLLAMA_URL", "http://localhost:11434");
    static final String MODEL  = System.getenv().getOrDefault("OLLAMA_MODEL", "qwen3.5:9b");
    static final ObjectMapper JSON = new ObjectMapper();
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final Path WORKSPACE = Path.of("workspace");

    // The tool "menu" we show to the model: a name, a description and a JSON schema
    static final List<Object> TOOLS = List.of(Map.of(
            "type", "function",
            "function", Map.of(
                    "name", "read_file",
                    "description", "Read a text file from the user's workspace folder",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of("path", Map.of(
                                    "type", "string",
                                    "description", "File name, e.g. BankAccount.java")),
                            "required", List.of("path")))));

    // The real Java code behind the tool
    // ⚠️ No safety check yet: "../../secret.txt" would work! We fix that in Step 3.
    static String readFile(String path) throws Exception {
        return Files.readString(WORKSPACE.resolve(path));
    }

    public static void main(String[] args) throws Exception {
        List<Object> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content",
                "You are a helpful coding assistant. You can read files in the user's workspace "
                + "with the read_file tool. Use it whenever the user asks about a file."));

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        System.out.println("Chatting with " + MODEL + " + read_file tool (type 'exit' to quit)\n");

        while (true) {
            System.out.print("\u001B[36myou> \u001B[0m");
            String line = in.readLine();
            if (line == null || line.equalsIgnoreCase("exit")) break;
            if (line.isBlank()) continue;
            messages.add(Map.of("role", "user", "content", line));

            JsonNode reply = chat(messages);
            messages.add(reply);

            // Did the model ask us to run a tool?
            JsonNode toolCalls = reply.path("tool_calls");
            if (toolCalls.isArray() && !toolCalls.isEmpty()) {
                for (JsonNode call : toolCalls) {
                    String name = call.at("/function/name").asText();
                    JsonNode arguments = call.at("/function/arguments");
                    System.out.println("\u001B[33m🔧 model wants: " + name + arguments + "\u001B[0m");

                    String result;
                    try {
                        result = readFile(arguments.path("path").asText());
                    } catch (Exception e) {
                        result = "ERROR: " + e;
                    }
                    // Send the tool result back as a "tool" message
                    messages.add(Map.of("role", "tool", "tool_name", name, "content", result));
                }
                // Ask the model again — now it can see the file contents
                reply = chat(messages);
                messages.add(reply);
            }
            System.out.println("\u001B[32mbot> \u001B[0m" + reply.path("content").asText() + "\n");
        }
    }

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
}
