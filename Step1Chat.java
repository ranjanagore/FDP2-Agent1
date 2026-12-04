import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * STEP 1 — A chat loop with memory.
 *
 * NEW IDEA: the model is stateless. It "remembers" only because WE send the
 * whole conversation (the messages list) with every request.
 * Bonus: streaming, so the answer appears word by word.
 *
 * Run:  java -cp "lib/*" Step1Chat.java      (type 'exit' to quit)
 */
public class Step1Chat {

    static final String OLLAMA = System.getenv().getOrDefault("OLLAMA_URL", "http://localhost:11434");
    static final String MODEL  = System.getenv().getOrDefault("OLLAMA_MODEL", "qwen3.5:9b");
    static final ObjectMapper JSON = new ObjectMapper();
    static final HttpClient HTTP = HttpClient.newHttpClient();

    public static void main(String[] args) throws Exception {
        // The conversation history — this list IS the model's memory
        List<Object> messages = new ArrayList<>();
        messages.add(Map.of("role", "system",
                "content", "You are a friendly Java mentor. Keep answers short and practical."));

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        System.out.println("Chatting with " + MODEL + " (type 'exit' to quit)\n");

        while (true) {
            System.out.print("\u001B[36myou> \u001B[0m");
            String line = in.readLine();
            if (line == null || line.equalsIgnoreCase("exit")) break;
            if (line.isBlank()) continue;

            messages.add(Map.of("role", "user", "content", line));
            String answer = streamChat(messages);
            messages.add(Map.of("role", "assistant", "content", answer));
        }
    }

    /** Sends the whole history and prints the reply as it streams in. */
    static String streamChat(List<Object> messages) throws Exception {
        Map<String, Object> body = Map.of(
                "model", MODEL,
                "messages", messages,
                "stream", true,           // Ollama sends one JSON line per chunk
                "think", false,
                "keep_alive", "30m");

        HttpRequest request = HttpRequest.newBuilder(URI.create(OLLAMA + "/api/chat"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                .build();
        HttpResponse<Stream<String>> response = HTTP.send(request, HttpResponse.BodyHandlers.ofLines());

        StringBuilder full = new StringBuilder();
        System.out.print("\u001B[32mbot> \u001B[0m");
        for (String chunk : (Iterable<String>) response.body()::iterator) {
            if (chunk.isBlank()) continue;
            JsonNode node = JSON.readTree(chunk);
            String piece = node.at("/message/content").asText("");
            System.out.print(piece);
            full.append(piece);
        }
        System.out.println("\n");
        return full.toString();
    }
}
