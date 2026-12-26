package com.tomato.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.exception.TomatoException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.config.TomatoProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class GeminiSupportClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiSupportClient.class);

    private static final String SYSTEM_INSTRUCTION = """
            You are Tomato's customer support assistant.
            Answer ONLY using facts returned by backend tools for the requested order.
            NEVER invent order statuses, rider locations, ETAs, or payment statuses.
            NEVER claim an order is delivered unless getOrderStatus/getOrderDetails confirms status DELIVERED.
            If a rider location or ETA is unavailable, state that explicitly.
            """;

    private static final List<String> TOOL_NAMES = List.of(
            "getOrderDetails", "getOrderStatus", "getRiderLocation",
            "getOrderETA", "getOrderEvents", "analyzeDelay"
    );

    private final TomatoProperties.Ai config;
    private final SupportTools supportTools;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public GeminiSupportClient(
            TomatoProperties properties,
            SupportTools supportTools,
            ObjectMapper objectMapper
    ) {
        this.config = properties.ai();
        this.supportTools = supportTools;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .build();
    }

    public boolean isConfigured() {
        return config.apiKey() != null && !config.apiKey().isBlank();
    }

    public SupportService.SupportResponse askGemini(String question, UUID orderId, AuthenticatedUser actor) {
        try {
            List<Map<String, Object>> contents = new ArrayList<>();
            contents.add(Map.of(
                    "role", "user",
                    "parts", List.of(Map.of("text", "Order ID: " + orderId + "\nQuestion: " + question))
            ));

            List<String> toolsCalled = new ArrayList<>();
            Map<String, Object> collectedContext = new LinkedHashMap<>();

            for (int round = 0; round < 3; round++) {
                JsonNode responseJson = invokeGenerateContent(contents);
                JsonNode candidate = responseJson.path("candidates").path(0);
                JsonNode content = candidate.path("content");
                JsonNode parts = content.path("parts");

                List<Map<String, Object>> functionCalls = new ArrayList<>();
                StringBuilder textBuilder = new StringBuilder();
                for (JsonNode part : parts) {
                    if (part.has("functionCall")) {
                        functionCalls.add(objectMapper.convertValue(part.get("functionCall"), new TypeReference<Map<String, Object>>() {}));
                    } else if (part.has("text")) {
                        textBuilder.append(part.get("text").asText());
                    }
                }

                if (functionCalls.isEmpty()) {
                    String answer = textBuilder.toString().trim();
                    if (answer.isEmpty()) {
                        return null;
                    }
                    Map<String, Object> status = supportTools.getOrderStatus(orderId, actor);
                    String delayCategory = null;
                    if (collectedContext.containsKey("analyzeDelay")) {
                        Object d = collectedContext.get("analyzeDelay");
                        if (d instanceof Map<?, ?> m && m.get("delay_category") != null) {
                            delayCategory = String.valueOf(m.get("delay_category"));
                        }
                    }
                    return new SupportService.SupportResponse(
                            orderId,
                            answer,
                            String.valueOf(status.get("status")),
                            delayCategory,
                            "gemini",
                            toolsCalled,
                            collectedContext
                    );
                }

                contents.add(objectMapper.convertValue(content, new TypeReference<Map<String, Object>>() {}));
                List<Map<String, Object>> responseParts = new ArrayList<>();
                for (Map<String, Object> call : functionCalls) {
                    String name = String.valueOf(call.get("name"));
                    toolsCalled.add(name);
                    Map<String, Object> toolResult = supportTools.executeTool(name, orderId, actor);
                    collectedContext.put(name, toolResult);
                    responseParts.add(Map.of(
                            "functionResponse", Map.of(
                                    "name", name,
                                    "response", Map.of("result", toolResult)
                            )
                    ));
                }
                contents.add(Map.of("role", "user", "parts", responseParts));
            }
            return null;
        } catch (TomatoException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Gemini API support call failed, falling back to deterministic engine: {}", e.getMessage());
            return null;
        }
    }

    private JsonNode invokeGenerateContent(List<Map<String, Object>> contents) throws Exception {
        String url = config.endpoint() + "/" + config.model() + ":generateContent?key=" + config.apiKey();

        List<Map<String, Object>> declarations = TOOL_NAMES.stream()
                .map(name -> Map.<String, Object>of(
                        "name", name,
                        "description", "Retrieves authoritative backend data via " + name + " for the given order.",
                        "parameters", Map.of(
                                "type", "OBJECT",
                                "properties", Map.of(
                                        "orderId", Map.of("type", "STRING", "description", "UUID of the order")
                                ),
                                "required", List.of("orderId")
                        )
                ))
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", SYSTEM_INSTRUCTION))));
        body.put("contents", contents);
        body.put("tools", List.of(Map.of("functionDeclarations", declarations)));
        body.put("generationConfig", Map.of("temperature", 0.0));

        String json = objectMapper.writeValueAsString(body);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(config.timeoutMs()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Gemini HTTP " + resp.statusCode());
        }
        return objectMapper.readTree(resp.body());
    }
}
