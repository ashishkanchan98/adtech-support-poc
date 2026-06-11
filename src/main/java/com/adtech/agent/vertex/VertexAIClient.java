package com.adtech.agent.vertex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.cloud.aiplatform.v1.*;
import com.google.protobuf.Struct;
import com.google.protobuf.util.JsonFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.*;

/**
 * LLM client — uses Groq (free, no credit card) with llama-3.3-70b.
 * Groq is OpenAI-API-compatible so we use the same REST format.
 *
 * Get free API key from: https://console.groq.com → API Keys
 * Set env var: GROQ_API_KEY=gsk_...
 */
@Slf4j
@Component
public class VertexAIClient {

    private static final String GROQ_URL = "https://api.groq.com/openai/v1/chat/completions";

    @Value("${groq.api-key}")
    private String groqApiKey;

    @Value("${groq.model:llama-3.3-70b-versatile}")
    private String model;

    @Value("${agent.system-prompt}")
    private String systemPrompt;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RestTemplate restTemplate = new RestTemplate();

    // ── Main generate method ──────────────────────────────────────────────────

    public GenerateContentResponse generate(List<Content> history, List<Tool> tools) {
        try {
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("model", model);
            requestBody.put("temperature", 0.2);
            requestBody.put("max_tokens", 2048);

            // ── Messages ──────────────────────────────────────────────────────
            ArrayNode messages = objectMapper.createArrayNode();

            // System message
            ObjectNode sysMsg = objectMapper.createObjectNode();
            sysMsg.put("role", "system");
            sysMsg.put("content", systemPrompt);
            messages.add(sysMsg);

            // Conversation history
            for (Content content : history) {
                for (Part part : content.getPartsList()) {
                    if (part.hasText() && !part.getText().isBlank()) {
                        ObjectNode msg = objectMapper.createObjectNode();
                        msg.put("role", mapRole(content.getRole()));
                        msg.put("content", part.getText());
                        messages.add(msg);

                    } else if (part.hasFunctionCall()) {
                        // Assistant requested a tool call
                        FunctionCall fc = part.getFunctionCall();
                        String argsJson = JsonFormat.printer().print(fc.getArgs());

                        ObjectNode toolCallObj = objectMapper.createObjectNode();
                        toolCallObj.put("id", "call_" + fc.getName());
                        toolCallObj.put("type", "function");
                        ObjectNode funcObj = objectMapper.createObjectNode();
                        funcObj.put("name", fc.getName());
                        funcObj.put("arguments", argsJson);
                        toolCallObj.set("function", funcObj);

                        ObjectNode msg = objectMapper.createObjectNode();
                        msg.put("role", "assistant");
                        msg.putNull("content");
                        msg.set("tool_calls", objectMapper.createArrayNode().add(toolCallObj));
                        messages.add(msg);

                    } else if (part.hasFunctionResponse()) {
                        // Tool result
                        FunctionResponse fr = part.getFunctionResponse();
                        String resultJson = JsonFormat.printer().print(fr.getResponse());

                        ObjectNode msg = objectMapper.createObjectNode();
                        msg.put("role", "tool");
                        msg.put("tool_call_id", "call_" + fr.getName());
                        msg.put("content", resultJson);
                        messages.add(msg);
                    }
                }
            }

            requestBody.set("messages", messages);

            // ── Tools ─────────────────────────────────────────────────────────
            if (!tools.isEmpty()) {
                ArrayNode toolsArray = objectMapper.createArrayNode();
                for (Tool tool : tools) {
                    for (FunctionDeclaration fd : tool.getFunctionDeclarationsList()) {
                        String schemaJson = JsonFormat.printer().print(fd.getParameters());
                        // Groq requires lowercase type values — protobuf serializes as uppercase
                        JsonNode schemaNode = lowercaseTypes(objectMapper.readTree(schemaJson));
                        ObjectNode toolNode = objectMapper.createObjectNode();
                        toolNode.put("type", "function");
                        ObjectNode funcNode = objectMapper.createObjectNode();
                        funcNode.put("name", fd.getName());
                        funcNode.put("description", fd.getDescription());
                        funcNode.set("parameters", schemaNode);
                        toolNode.set("function", funcNode);
                        toolsArray.add(toolNode);
                    }
                }
                requestBody.set("tools", toolsArray);
                requestBody.put("tool_choice", "auto");
            }

            // ── Send request with retry on 429 ───────────────────────────────
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(groqApiKey);
            HttpEntity<String> entity = new HttpEntity<>(requestBody.toString(), headers);

            log.info("Calling Groq API model={}", model);

            int maxRetries = 4;
            int waitMs = 15000; // start with 15s
            Exception lastEx = null;

            for (int attempt = 1; attempt <= maxRetries; attempt++) {
                try {
                    ResponseEntity<String> response = restTemplate.postForEntity(GROQ_URL, entity, String.class);
                    log.info("Groq response status={} attempt={}", response.getStatusCode(), attempt);
                    return parseGroqResponse(response.getBody());
                } catch (org.springframework.web.client.HttpClientErrorException e) {
                    if (e.getStatusCode().value() == 429) {
                        lastEx = e;
                        log.warn("Groq rate limit hit (attempt {}/{}), waiting {}ms...", attempt, maxRetries, waitMs);
                        Thread.sleep(waitMs);
                        waitMs = Math.min(waitMs * 2, 60000); // exponential backoff, max 60s
                    } else {
                        throw e;
                    }
                }
            }
            throw new RuntimeException("Groq rate limit — all retries exhausted", lastEx);

        } catch (Exception e) {
            log.error("Groq API call failed: {}", e.getMessage(), e);
            throw new RuntimeException("Groq API call failed: " + e.getMessage(), e);
        }
    }

    // ── Parse Groq response → GenerateContentResponse protobuf ───────────────

    private GenerateContentResponse parseGroqResponse(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);

        if (root.has("error")) {
            throw new RuntimeException("Groq error: " + root.get("error").get("message").asText());
        }

        JsonNode choice = root.get("choices").get(0);
        JsonNode message = choice.get("message");
        String finishReason = choice.get("finish_reason").asText();
        log.info("Groq finish_reason={}", finishReason);

        Content.Builder contentBuilder = Content.newBuilder().setRole("model");

        // Tool calls
        if (message.has("tool_calls") && !message.get("tool_calls").isNull()
                && message.get("tool_calls").size() > 0) {

            for (JsonNode toolCall : message.get("tool_calls")) {
                JsonNode func = toolCall.get("function");
                String name = func.get("name").asText();
                String argsStr = func.get("arguments").asText();

                Struct.Builder structBuilder = Struct.newBuilder();
                JsonFormat.parser().merge(argsStr, structBuilder);

                contentBuilder.addParts(Part.newBuilder()
                    .setFunctionCall(FunctionCall.newBuilder()
                        .setName(name)
                        .setArgs(structBuilder.build())
                        .build())
                    .build());
            }

        } else {
            // Text response
            String text = message.has("content") && !message.get("content").isNull()
                ? message.get("content").asText() : "";
            contentBuilder.addParts(Part.newBuilder().setText(text).build());
        }

        return GenerateContentResponse.newBuilder()
            .addCandidates(Candidate.newBuilder()
                .setContent(contentBuilder.build())
                .build())
            .build();
    }

    // ── Schema helper — convert protobuf uppercase types to JSON Schema lowercase ──

    private JsonNode lowercaseTypes(JsonNode node) {
        if (node.isObject()) {
            ObjectNode obj = (ObjectNode) node;
            ObjectNode result = objectMapper.createObjectNode();
            node.fields().forEachRemaining(entry -> {
                String key = entry.getKey();
                JsonNode val = entry.getValue();
                if (key.equals("type") && val.isTextual()) {
                    // Convert STRING → string, OBJECT → object, INTEGER → integer etc.
                    result.put(key, val.asText().toLowerCase());
                } else {
                    result.set(key, lowercaseTypes(val));
                }
            });
            return result;
        } else if (node.isArray()) {
            ArrayNode arr = objectMapper.createArrayNode();
            node.forEach(item -> arr.add(lowercaseTypes(item)));
            return arr;
        }
        return node;
    }

    // ── Static helpers (unchanged — used by AgentOrchestrator) ───────────────

    private String mapRole(String role) {
        return switch (role) {
            case "model" -> "assistant";
            case "tool"  -> "tool";
            default      -> role;
        };
    }

    public static Content userMessage(String text) {
        return Content.newBuilder()
            .setRole("user")
            .addParts(Part.newBuilder().setText(text).build())
            .build();
    }

    public static Content toolResultMessage(String functionName, Map<String, Object> result) {
        try {
            String json = new ObjectMapper().writeValueAsString(result);
            Struct.Builder structBuilder = Struct.newBuilder();
            JsonFormat.parser().merge(json, structBuilder);

            return Content.newBuilder()
                .setRole("tool")
                .addParts(Part.newBuilder()
                    .setFunctionResponse(FunctionResponse.newBuilder()
                        .setName(functionName)
                        .setResponse(structBuilder.build())
                        .build())
                    .build())
                .build();
        } catch (Exception e) {
            throw new RuntimeException("Failed to build tool result", e);
        }
    }

    public static boolean hasFunctionCalls(GenerateContentResponse response) {
        if (response.getCandidatesCount() == 0) return false;
        return response.getCandidates(0).getContent().getPartsList()
            .stream().anyMatch(Part::hasFunctionCall);
    }

    public static List<FunctionCall> extractFunctionCalls(GenerateContentResponse response) {
        return response.getCandidates(0).getContent().getPartsList()
            .stream().filter(Part::hasFunctionCall)
            .map(Part::getFunctionCall).toList();
    }

    public static String extractText(GenerateContentResponse response) {
        return response.getCandidates(0).getContent().getPartsList()
            .stream().filter(Part::hasText)
            .map(Part::getText).findFirst().orElse("");
    }
}
