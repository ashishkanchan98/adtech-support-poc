package com.adtech.agent.tools;

import com.adtech.agent.apis.*;
import com.google.cloud.aiplatform.v1.FunctionCall;
import com.google.protobuf.Struct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Routes Gemini function calls to the actual underlying APIs.
 * All existing APIs are injected — this class is just the switch.
 *
 * Each tool call runs async so Gemini's parallel tool requests
 * actually execute in parallel (not sequentially).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ToolExecutor {

    private final CampaignApiClient campaignApi;
    private final SegmentApiClient segmentApi;
    private final CreativeApiClient creativeApi;
    private final PixelApiClient pixelApi;
    private final BrandSafetyApiClient brandSafetyApi;
    private final DealApiClient dealApi;
    private final FraudApiClient fraudApi;
    private final ReportingApiClient reportingApi;
    private final KnowledgeBaseClient knowledgeBase;

    /**
     * Execute a single tool call asynchronously.
     * Returns a future of the result map to be fed back to Gemini.
     */
    @Async
    public CompletableFuture<ToolResult> execute(FunctionCall call) {
        String name = call.getName();
        Map<String, Object> args = structToMap(call.getArgs());

        log.info("Executing tool: {} with args: {}", name, args);

        try {
            Map<String, Object> result = switch (name) {

                // Campaign
                case "getCampaignStatus" ->
                        campaignApi.getCampaignStatus((String) args.get("campaignId"));

                case "getCampaignFrequencySettings" ->
                        campaignApi.getFrequencySettings((String) args.get("campaignId"));

                case "getHourlySpendCurve" ->
                        campaignApi.getHourlySpendCurve(
                                (String) args.get("campaignId"),
                                args.containsKey("days") ? ((Number) args.get("days")).intValue() : 3);

                case "getPacingSettings" ->
                        campaignApi.getPacingSettings((String) args.get("campaignId"));

                case "getPerformanceMetrics" ->
                        campaignApi.getPerformanceMetrics(
                                (String) args.get("campaignId"),
                                (String) args.get("dateRange"));

                // Segment
                case "getSegmentStatus" ->
                        segmentApi.getSegmentStatus((String) args.get("segmentId"));

                case "getSegmentUploadLog" ->
                        segmentApi.getUploadLog((String) args.get("segmentId"));

                // Creative
                case "getCreativeStatus" ->
                        creativeApi.getStatus((String) args.get("creativeId"));

                case "getCreativeAsset" ->
                        creativeApi.getAsset((String) args.get("creativeId"));

                // Pixel / Attribution
                case "getPixelFireLog" ->
                        pixelApi.getFireLog(
                                (String) args.get("pixelId"),
                                args.containsKey("hours") ? ((Number) args.get("hours")).intValue() : 24);

                case "getAttributionWindowSettings" ->
                        pixelApi.getAttributionWindow((String) args.get("campaignId"));

                case "getConversionMatchRate" ->
                        pixelApi.getMatchRate((String) args.get("pixelId"));

                // Brand Safety
                case "getBrandSafetySettings" ->
                        brandSafetyApi.getSettings((String) args.get("lineItemId"));

                case "getPlacementReport" ->
                        brandSafetyApi.getPlacementReport(
                                (String) args.get("lineItemId"),
                                args.containsKey("days") ? ((Number) args.get("days")).intValue() : 7);

                // PMP Deals
                case "getDealStatus" ->
                        dealApi.getDealStatus((String) args.get("dealId"));

                case "getDealBidStream" ->
                        dealApi.getBidStream(
                                (String) args.get("dealId"),
                                args.containsKey("hours") ? ((Number) args.get("hours")).intValue() : 6);

                case "getSeatMapping" ->
                        dealApi.getSeatMapping((String) args.get("dealId"));

                // IVT / Fraud
                case "getClickLog" ->
                        fraudApi.getClickLog(
                                (String) args.get("campaignId"),
                                args.containsKey("hours") ? ((Number) args.get("hours")).intValue() : 48);

                case "getIVTReport" ->
                        fraudApi.getIVTReport(
                                (String) args.get("campaignId"),
                                (String) args.getOrDefault("vendor", "IAS"));

                // Reporting
                case "getDSPImpressionReport" ->
                        reportingApi.getDSPReport(
                                (String) args.get("campaignId"),
                                (String) args.get("startDate"),
                                (String) args.get("endDate"));

                case "getGAMReport" ->
                        reportingApi.getGAMReport(
                                (String) args.get("lineItemId"),
                                (String) args.get("startDate"),
                                (String) args.get("endDate"));

                case "getDiscrepancyLog" ->
                        reportingApi.getDiscrepancyLog((String) args.get("campaignId"));

                // Knowledge Base
                case "searchKnowledgeBase" ->
                        knowledgeBase.search(
                                (String) args.get("query"),
                                args.containsKey("maxResults") ? ((Number) args.get("maxResults")).intValue() : 3);

                default -> {
                    log.warn("Unknown tool called: {}", name);
                    yield Map.of("error", "Unknown tool: " + name);
                }
            };

            log.info("Tool {} completed successfully", name);
            return CompletableFuture.completedFuture(new ToolResult(name, result, null));

        } catch (Exception e) {
            log.error("Tool {} failed: {}", name, e.getMessage());
            return CompletableFuture.completedFuture(
                    new ToolResult(name, Map.of("error", e.getMessage()), e));
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> structToMap(Struct struct) {
        try {
            String json = com.google.protobuf.util.JsonFormat.printer().print(struct);
            return new com.fasterxml.jackson.databind.ObjectMapper()
                    .readValue(json, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    public record ToolResult(String toolName, Map<String, Object> result, Exception error) {
        public boolean isError() { return error != null; }
    }
}
