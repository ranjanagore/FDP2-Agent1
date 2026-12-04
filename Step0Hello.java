import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

/**
 * STEP 0 — "An LLM is just an HTTP API."
 *
 * One POST request to Ollama, one answer back. No magic.
 *
 * Run:  java -cp "lib/*" Step0Hello.java "What is a REST API?"
 */
public class Step0Hello {

    static final String OLLAMA = System.getenv().getOrDefault("OLLAMA_URL", "http://localhost:11434");
    static final String MODEL  = System.getenv().getOrDefault("OLLAMA_MODEL", "qwen3.5:9b");

    public static void main(String[] args) throws Exception {
        String question = args.length > 0 ? String.join(" ", args)
                                          : "Explain what a REST API is in two sentences.";
        ObjectMapper json = new ObjectMapper();

        // 1. Build the request body (the same JSON you could send with curl)
        Map<String, Object> body = Map.of(
                "model", MODEL,
                "stream", false,
                "think", false,
                "messages", List.of(Map.of("role", "user", "content", question)));

        // 2. POST it to the local Ollama server
        HttpRequest request = HttpRequest.newBuilder(URI.create(OLLAMA + "/api/chat"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());

        // 3. Read the answer from the JSON response
        JsonNode reply = json.readTree(response.body());
        System.out.println(reply.at("/message/content").asText());
    }
}
