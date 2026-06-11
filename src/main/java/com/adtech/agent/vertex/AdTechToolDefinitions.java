package com.adtech.agent.vertex;

import com.google.cloud.aiplatform.v1.*;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Defines all tools (functions) that Gemini can call.
 * Each tool maps to an existing internal or external API.
 * Gemini reads these definitions to decide WHICH tools to call for a given query.
 */
@Component
public class AdTechToolDefinitions {

    public List<Tool> getAllTools() {
        return List.of(Tool.newBuilder()
                .addAllFunctionDeclarations(List.of(
                        getCampaignStatus(),
                        getCampaignFrequencySettings(),
                        getHourlySpendCurve(),
                        getPacingSettings(),
                        getPerformanceMetrics(),
                        getSegmentStatus(),
                        getSegmentUploadLog(),
                        getCreativeStatus(),
                        getCreativeAsset(),
                        getPixelFireLog(),
                        getAttributionWindowSettings(),
                        getConversionMatchRate(),
                        getBrandSafetySettings(),
                        getPlacementReport(),
                        getDealStatus(),
                        getDealBidStream(),
                        getSeatMapping(),
                        getClickLog(),
                        getIVTReport(),
                        getDSPImpressionReport(),
                        getGAMReport(),
                        getDiscrepancyLog(),
                        searchKnowledgeBase()
                ))
                .build());
    }

    // ── Campaign tools ────────────────────────────────────────────────────────

    private FunctionDeclaration getCampaignStatus() {
        return FunctionDeclaration.newBuilder()
                .setName("getCampaignStatus")
                .setDescription("Fetch live status of a campaign: active/paused state, budget remaining, bid settings, audience size, and flight dates.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string", "description": "The campaign ID"},
                        "advertiserId": {"type": "string", "description": "Advertiser ID (optional, for scope)"}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getCampaignFrequencySettings() {
        return FunctionDeclaration.newBuilder()
                .setName("getCampaignFrequencySettings")
                .setDescription("Returns frequency cap configuration at campaign and line item level.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getHourlySpendCurve() {
        return FunctionDeclaration.newBuilder()
                .setName("getHourlySpendCurve")
                .setDescription("Returns hourly spend breakdown over last N days to diagnose pacing issues.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"},
                        "days": {"type": "integer", "description": "Number of days to look back (default 3)"}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getPacingSettings() {
        return FunctionDeclaration.newBuilder()
                .setName("getPacingSettings")
                .setDescription("Returns pacing mode (ASAP, Even, Ahead) and daily budget settings for a campaign.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getPerformanceMetrics() {
        return FunctionDeclaration.newBuilder()
                .setName("getPerformanceMetrics")
                .setDescription("Returns ROAS, CTR, CPC, impressions, conversions for a campaign over a date range.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"},
                        "dateRange": {"type": "string", "description": "e.g. '7d', '14d', '30d'"}
                      },
                      "required": ["campaignId", "dateRange"]
                    }"""))
                .build();
    }

    // ── Audience / Segment tools ──────────────────────────────────────────────

    private FunctionDeclaration getSegmentStatus() {
        return FunctionDeclaration.newBuilder()
                .setName("getSegmentStatus")
                .setDescription("Returns processing state, size, and match rate of an audience segment.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "segmentId": {"type": "string"}
                      },
                      "required": ["segmentId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getSegmentUploadLog() {
        return FunctionDeclaration.newBuilder()
                .setName("getSegmentUploadLog")
                .setDescription("Returns parse errors and rejection reasons from the last segment upload.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "segmentId": {"type": "string"}
                      },
                      "required": ["segmentId"]
                    }"""))
                .build();
    }

    // ── Creative tools ────────────────────────────────────────────────────────

    private FunctionDeclaration getCreativeStatus() {
        return FunctionDeclaration.newBuilder()
                .setName("getCreativeStatus")
                .setDescription("Returns creative review status, rejection reason code, and policy violation details.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "creativeId": {"type": "string"}
                      },
                      "required": ["creativeId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getCreativeAsset() {
        return FunctionDeclaration.newBuilder()
                .setName("getCreativeAsset")
                .setDescription("Returns creative metadata: dimensions, format, file size, click URL, declared attributes.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "creativeId": {"type": "string"}
                      },
                      "required": ["creativeId"]
                    }"""))
                .build();
    }

    // ── Pixel / Attribution tools ─────────────────────────────────────────────

    private FunctionDeclaration getPixelFireLog() {
        return FunctionDeclaration.newBuilder()
                .setName("getPixelFireLog")
                .setDescription("Returns pixel firing events: timestamps, user agents, IP ranges, event types.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "pixelId": {"type": "string"},
                        "hours": {"type": "integer", "description": "Look-back window in hours"}
                      },
                      "required": ["pixelId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getAttributionWindowSettings() {
        return FunctionDeclaration.newBuilder()
                .setName("getAttributionWindowSettings")
                .setDescription("Returns click-through and view-through attribution window settings for a campaign.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getConversionMatchRate() {
        return FunctionDeclaration.newBuilder()
                .setName("getConversionMatchRate")
                .setDescription("Returns cookie/device ID match rate for attribution — key for diagnosing ITP/cookieless issues.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "pixelId": {"type": "string"}
                      },
                      "required": ["pixelId"]
                    }"""))
                .build();
    }

    // ── Brand Safety tools ────────────────────────────────────────────────────

    private FunctionDeclaration getBrandSafetySettings() {
        return FunctionDeclaration.newBuilder()
                .setName("getBrandSafetySettings")
                .setDescription("Returns brand safety tier, blocklists, and third-party verification vendor settings for a line item.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "lineItemId": {"type": "string"}
                      },
                      "required": ["lineItemId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getPlacementReport() {
        return FunctionDeclaration.newBuilder()
                .setName("getPlacementReport")
                .setDescription("Returns top domains and apps where ads served, with IVT rates and brand safety flags.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "lineItemId": {"type": "string"},
                        "days": {"type": "integer"}
                      },
                      "required": ["lineItemId"]
                    }"""))
                .build();
    }

    // ── PMP Deal tools ────────────────────────────────────────────────────────

    private FunctionDeclaration getDealStatus() {
        return FunctionDeclaration.newBuilder()
                .setName("getDealStatus")
                .setDescription("Returns PMP deal sync state between DSP and SSP, including activation status.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "dealId": {"type": "string"}
                      },
                      "required": ["dealId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getDealBidStream() {
        return FunctionDeclaration.newBuilder()
                .setName("getDealBidStream")
                .setDescription("Returns bid request/response counts for a PMP deal over a time window.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "dealId": {"type": "string"},
                        "hours": {"type": "integer"}
                      },
                      "required": ["dealId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getSeatMapping() {
        return FunctionDeclaration.newBuilder()
                .setName("getSeatMapping")
                .setDescription("Returns buyer seat ID configured on a deal and the DSP's registered seat ID — critical for diagnosing zero-bid-request issues.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "dealId": {"type": "string"}
                      },
                      "required": ["dealId"]
                    }"""))
                .build();
    }

    // ── IVT / Fraud tools ─────────────────────────────────────────────────────

    private FunctionDeclaration getClickLog() {
        return FunctionDeclaration.newBuilder()
                .setName("getClickLog")
                .setDescription("Returns click events with IP addresses, user agents, device IDs for fraud analysis.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"},
                        "hours": {"type": "integer"}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getIVTReport() {
        return FunctionDeclaration.newBuilder()
                .setName("getIVTReport")
                .setDescription("Calls IAS or DoubleVerify API to classify traffic as SIVT/GIVT and return fraud scores by domain.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"},
                        "vendor": {"type": "string", "enum": ["IAS", "DOUBLEVERIFY"]}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    // ── Reporting Discrepancy tools ───────────────────────────────────────────

    private FunctionDeclaration getDSPImpressionReport() {
        return FunctionDeclaration.newBuilder()
                .setName("getDSPImpressionReport")
                .setDescription("Returns impression counts from the DSP reporting API for a campaign and date range.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"},
                        "startDate": {"type": "string"},
                        "endDate": {"type": "string"}
                      },
                      "required": ["campaignId", "startDate", "endDate"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getGAMReport() {
        return FunctionDeclaration.newBuilder()
                .setName("getGAMReport")
                .setDescription("Queries Google Ad Manager API for impression/click data on a matching line item.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "lineItemId": {"type": "string"},
                        "startDate": {"type": "string"},
                        "endDate": {"type": "string"}
                      },
                      "required": ["lineItemId", "startDate", "endDate"]
                    }"""))
                .build();
    }

    private FunctionDeclaration getDiscrepancyLog() {
        return FunctionDeclaration.newBuilder()
                .setName("getDiscrepancyLog")
                .setDescription("Returns historical DSP vs third-party impression discrepancy percentages for a campaign.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "campaignId": {"type": "string"}
                      },
                      "required": ["campaignId"]
                    }"""))
                .build();
    }

    // ── Knowledge Base ────────────────────────────────────────────────────────

    private FunctionDeclaration searchKnowledgeBase() {
        return FunctionDeclaration.newBuilder()
                .setName("searchKnowledgeBase")
                .setDescription("Searches the AdTech support knowledge base for troubleshooting guides, policy docs, and how-to articles.")
                .setParameters(schema("""
                    {
                      "type": "object",
                      "properties": {
                        "query": {"type": "string", "description": "Natural language search query"},
                        "maxResults": {"type": "integer", "description": "Max docs to return (default 3)"}
                      },
                      "required": ["query"]
                    }"""))
                .build();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    // protobuf JsonFormat requires Type enum as uppercase (STRING, OBJECT, etc.)
    // but JSON Schema uses lowercase — convert before parsing.
    private static final Pattern JSON_TYPE = Pattern.compile("\"type\"\\s*:\\s*\"([a-z]+)\"");

    private Schema schema(String json) {
        try {
            String protoJson = JSON_TYPE.matcher(json)
                    .replaceAll(r -> "\"type\": \"" + r.group(1).toUpperCase() + "\"");
            Schema.Builder builder = Schema.newBuilder();
            com.google.protobuf.util.JsonFormat.parser().merge(protoJson, builder);
            return builder.build();
        } catch (Exception e) {
            throw new RuntimeException("Invalid schema JSON", e);
        }
    }
}
