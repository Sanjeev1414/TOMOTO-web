package com.tomato.live.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Google Gemini over its REST API (generateContent with function calling).
 * Same loop as Claude: send question + tool declarations -> Gemini asks for a function -> we run it
 * (with the caller's access checks) -> send the result back -> repeat until it writes the sentence.
 */
public class GeminiSupportLlm implements SupportLlm {

    private static final Logger log = LoggerFactory.getLogger(GeminiSupportLlm.class);
    static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    static final int MAX_TURNS = 4;

    private final RestClient http;
    private final ObjectMapper json;
    private final String model;

    public GeminiSupportLlm(String apiKey, String model, long timeoutMs, ObjectMapper json) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        this.http = RestClient.builder()
                .baseUrl(BASE_URL)
                .requestFactory(factory)
                .defaultHeader("x-goog-api-key", apiKey) // header, never in the URL (URLs end up in logs)
                .build();
        this.json = json;
        this.model = model;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public Optional<String> answer(UUID orderId, String question, ToolRunner tools) {
        ObjectNode request = json.createObjectNode();
        request.putObject("systemInstruction").putArray("parts").addObject().put("text", ClaudeSupportLlm.SYSTEM_PROMPT);
        ArrayNode declarations = request.putArray("tools").addObject().putArray("functionDeclarations");
        declare(declarations, SupportTools.GET_ORDER, "Current status, payment, rider assignment and ETA of an order.");
        declare(declarations, SupportTools.GET_TIMELINE, "Every status change of an order with time.");
        declare(declarations, SupportTools.GET_DELAY_REASON, "Why an order is late (or ON_TIME), decided by rules from real data.");
        request.putObject("generationConfig").put("temperature", 0.2).put("maxOutputTokens", 400);
        ArrayNode contents = request.putArray("contents");
        contents.addObject().put("role", "user").putArray("parts").addObject()
                .put("text", "Order id: " + orderId + "\n<customer_message>\n" + question + "\n</customer_message>");

        for (int turn = 0; turn < MAX_TURNS; turn++) {
            JsonNode response = http.post().uri("/models/{model}:generateContent", model)
                    .body(json.writeValueAsString(request))
                    .header("Content-Type", "application/json")
                    .retrieve().body(JsonNode.class);
            JsonNode content = response == null ? null : response.path("candidates").path(0).path("content");
            if (content == null || content.isMissingNode()) {
                log.warn("Gemini returned no candidate; using template answer");
                return Optional.empty();
            }
            ArrayNode results = json.createArrayNode();
            StringBuilder text = new StringBuilder();
            for (JsonNode part : content.path("parts")) {
                if (part.has("functionCall")) {
                    JsonNode call = part.get("functionCall");
                    String name = call.path("name").asString();
                    SupportTools.ToolResult result = tools.run(name, call.path("args").path("order_id").asString(null));
                    ObjectNode fr = results.addObject().putObject("functionResponse");
                    fr.put("name", name);
                    fr.set("response", json.readTree(result.json()));
                } else if (part.has("text")) {
                    text.append(part.get("text").asString());
                }
            }
            if (results.isEmpty()) {
                String answer = text.toString().trim();
                return answer.isEmpty() ? Optional.empty() : Optional.of(answer);
            }
            contents.add(content); // the model's turn with its function calls
            ObjectNode reply = contents.addObject();
            reply.put("role", "user");
            reply.set("parts", results); // all function results of this turn in one message
        }
        return Optional.empty();
    }

    private static void declare(ArrayNode declarations, String name, String description) {
        ObjectNode fn = declarations.addObject();
        fn.put("name", name).put("description", description);
        ObjectNode params = fn.putObject("parameters");
        params.put("type", "OBJECT");
        params.putObject("properties").putObject("order_id").put("type", "STRING").put("description", "The order id (UUID)");
        params.putArray("required").add("order_id");
    }
}
