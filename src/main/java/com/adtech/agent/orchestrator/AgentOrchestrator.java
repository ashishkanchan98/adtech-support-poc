package com.adtech.agent.orchestrator;

import com.adtech.agent.tools.ToolExecutor;
import com.adtech.agent.tools.ToolExecutor.ToolResult;
import com.adtech.agent.vertex.AdTechToolDefinitions;
import com.adtech.agent.vertex.VertexAIClient;
import com.google.cloud.aiplatform.v1.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOrchestrator {

    private final VertexAIClient vertexAI;
    private final AdTechToolDefinitions toolDefinitions;
    private final ToolExecutor toolExecutor;

    @Value("${agent.max-tool-calls:6}")
    private int maxToolCalls;

    public AgentResponse process(String userQuery, AgentContext context) {
        log.info("Processing query for advertiser={}: {}", context.advertiserId(), userQuery);

        List<Content> history = new ArrayList<>();
        history.add(VertexAIClient.userMessage(buildContextualQuery(userQuery, context)));

        List<Tool> tools = toolDefinitions.getAllTools();
        int toolCallRound = 0;
        List<String> toolsUsed = new ArrayList<>();

        while (toolCallRound < maxToolCalls) {
            GenerateContentResponse response = vertexAI.generate(history, tools);

            if (!VertexAIClient.hasFunctionCalls(response)) {
                String answer = VertexAIClient.extractText(response);
                log.info("Agent completed in {} tool rounds, tools used: {}", toolCallRound, toolsUsed);
                return new AgentResponse(answer, toolsUsed, toolCallRound);
            }

            List<FunctionCall> functionCalls = VertexAIClient.extractFunctionCalls(response);
            log.info("Round {}: Gemini requested {} tool calls: {}",
                    toolCallRound + 1, functionCalls.size(),
                    functionCalls.stream().map(FunctionCall::getName).toList());

            history.add(response.getCandidates(0).getContent());

            List<CompletableFuture<ToolResult>> futures = functionCalls.stream()
                    .map(toolExecutor::execute)
                    .toList();

            List<ToolResult> results = futures.stream()
                    .map(CompletableFuture::join)
                    .toList();

            results.forEach(result -> {
                toolsUsed.add(result.toolName());
                history.add(VertexAIClient.toolResultMessage(result.toolName(), result.result()));
            });

            toolCallRound++;
        }

        log.warn("Hit max tool call rounds ({}), requesting final summary", maxToolCalls);
        history.add(VertexAIClient.userMessage(
                "Based on all the information gathered so far, provide your best diagnosis and recommendations."));
        GenerateContentResponse finalResponse = vertexAI.generate(history, List.of());
        return new AgentResponse(VertexAIClient.extractText(finalResponse), toolsUsed, toolCallRound);
    }

    private String buildContextualQuery(String userQuery, AgentContext context) {
        StringBuilder sb = new StringBuilder(userQuery);
        sb.append("\n\n[Context]");
        if (context.advertiserId() != null) sb.append("\nAdvertiser ID: ").append(context.advertiserId());
        if (context.campaignId() != null)   sb.append("\nCampaign ID: ").append(context.campaignId());
        if (context.lineItemId() != null)   sb.append("\nLine item ID: ").append(context.lineItemId());
        if (context.creativeId() != null)   sb.append("\nCreative ID: ").append(context.creativeId());
        if (context.dealId() != null)       sb.append("\nDeal ID: ").append(context.dealId());
        if (context.pixelId() != null)      sb.append("\nPixel ID: ").append(context.pixelId());
        if (context.segmentId() != null)    sb.append("\nSegment ID: ").append(context.segmentId());
        return sb.toString();
    }

    public record AgentContext(
            String advertiserId, String campaignId, String lineItemId,
            String creativeId, String dealId, String pixelId,
            String segmentId, String accountTier) {}

    public record AgentResponse(String answer, List<String> toolsUsed, int toolRounds) {}
}
