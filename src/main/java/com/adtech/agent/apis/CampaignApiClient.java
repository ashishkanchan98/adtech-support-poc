package com.adtech.agent.apis;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MOCK CampaignApiClient — hardcoded realistic responses for POC.
 *
 * Scenario routing by campaignId suffix:
 *   ends with 1  → PAUSED + budget exhausted + bid below floor   (delivery failure)
 *   ends with 2  → ACTIVE + healthy budget + good bid            (healthy campaign)
 *   ends with 3  → ACTIVE + budget ok + bid below floor          (bid problem only)
 *   anything else→ PAUSED + budget exhausted (default bad state)
 *
 * To replace with real API: swap each method body with a WebClient call
 * to your internal ads platform at ${adtech.apis.ads-platform-url}.
 */
@Component
public class CampaignApiClient {

    // ── Campaign Status ───────────────────────────────────────────────────────
    //
    // Maps to tool: getCampaignStatus(campaignId)
    // Called by ToolExecutor → case "getCampaignStatus"
    //
    // Fields Gemini uses:
    //   status          → is campaign running or blocked?
    //   budgetRemaining → if $0.00, delivery stops
    //   bidFloor        → minimum CPM the SSP will accept
    //   currentBid      → what DSP is bidding — must be >= bidFloor
    //   audienceSize    → must be >= 1000 for segment targeting
    //   flightEnd       → if past today, campaign is ended

    public Map<String, Object> getCampaignStatus(String campaignId) {

        // Scenario A — PAUSED + budget exhausted + bid below floor
        // Use campaignId ending in 1, e.g. CMP-4491
        if (campaignId != null && campaignId.endsWith("1")) {
            return Map.ofEntries(
                Map.entry("campaignId",       campaignId),
                Map.entry("status",           "PAUSED"),
                Map.entry("budgetRemaining",  "$0.00"),
                Map.entry("dailyBudget",      "$500.00"),
                Map.entry("bidFloor",         "$1.20"),
                Map.entry("currentBid",       "$0.95"),
                Map.entry("audienceSize",     "0"),
                Map.entry("flightStart",      "2024-05-01"),
                Map.entry("flightEnd",        "2024-07-30"),
                Map.entry("impressionsToday", "0"),
                Map.entry("issues",           List.of(
                    "PAUSED — must be manually resumed",
                    "Budget exhausted — $0.00 remaining of $500.00 daily",
                    "Bid $0.95 is below floor $1.20 — will lose all auctions",
                    "Audience size is 0 — segment upload may have failed"
                ))
            );
        }

        // Scenario B — ACTIVE + healthy (use campaignId ending in 2, e.g. CMP-4492)
        if (campaignId != null && campaignId.endsWith("2")) {
            return Map.ofEntries(
                Map.entry("campaignId",       campaignId),
                Map.entry("status",           "ACTIVE"),
                Map.entry("budgetRemaining",  "$312.40"),
                Map.entry("dailyBudget",      "$500.00"),
                Map.entry("bidFloor",         "$1.10"),
                Map.entry("currentBid",       "$1.35"),
                Map.entry("audienceSize",     "142500"),
                Map.entry("flightStart",      "2024-05-01"),
                Map.entry("flightEnd",        "2024-07-30"),
                Map.entry("impressionsToday", "48320"),
                Map.entry("issues",           List.of())
            );
        }

        // Scenario C — ACTIVE but bid below floor (use campaignId ending in 3, e.g. CMP-4493)
        if (campaignId != null && campaignId.endsWith("3")) {
            return Map.ofEntries(
                Map.entry("campaignId",       campaignId),
                Map.entry("status",           "ACTIVE"),
                Map.entry("budgetRemaining",  "$287.00"),
                Map.entry("dailyBudget",      "$500.00"),
                Map.entry("bidFloor",         "$2.50"),
                Map.entry("currentBid",       "$1.80"),
                Map.entry("audienceSize",     "98400"),
                Map.entry("flightStart",      "2024-05-01"),
                Map.entry("flightEnd",        "2024-07-30"),
                Map.entry("impressionsToday", "0"),
                Map.entry("issues",           List.of(
                    "Bid $1.80 is $0.70 below floor $2.50 — winning zero auctions",
                    "Raise bid to minimum $2.50 to start delivering"
                ))
            );
        }

        // Default — PAUSED + exhausted
        return Map.ofEntries(
            Map.entry("campaignId",       campaignId != null ? campaignId : "UNKNOWN"),
            Map.entry("status",           "PAUSED"),
            Map.entry("budgetRemaining",  "$0.00"),
            Map.entry("dailyBudget",      "$500.00"),
            Map.entry("bidFloor",         "$1.20"),
            Map.entry("currentBid",       "$0.95"),
            Map.entry("audienceSize",     "0"),
            Map.entry("flightStart",      "2024-05-01"),
            Map.entry("flightEnd",        "2024-07-30"),
            Map.entry("impressionsToday", "0"),
            Map.entry("issues",           List.of(
                "PAUSED — must be manually resumed",
                "Budget exhausted",
                "Bid below floor"
            ))
        );
    }

    // ── Frequency Settings ────────────────────────────────────────────────────
    //
    // Maps to tool: getCampaignFrequencySettings(campaignId)
    // Gemini uses this to diagnose: are users being over-served,
    // capping out too fast, or audience too small to reach?

    public Map<String, Object> getFrequencySettings(String campaignId) {
        return Map.ofEntries(
            Map.entry("campaignId",              campaignId),
            Map.entry("campaignLevelCapEnabled", true),
            Map.entry("campaignLevelCap",        "5 impressions per day"),
            Map.entry("lineItemCount",           4),
            Map.entry("lineItemCap",             "5 impressions per day per line item"),
            Map.entry("effectiveMaxPerUser",     "20 per day (4 line items × 5)"),
            Map.entry("crossDeviceCapEnabled",   false),
            Map.entry("warning",                 "Campaign cap + line item caps are additive. " +
                                                  "A single user can see 20 ads/day. " +
                                                  "Recommend: remove campaign cap, keep line item cap at 2/day.")
        );
    }

    // ── Hourly Spend Curve ────────────────────────────────────────────────────
    //
    // Maps to tool: getHourlySpendCurve(campaignId, days)
    // Gemini uses this to diagnose pacing — was budget burned early in the day?
    // ASAP pacing exhausts budget at peak morning traffic hours.

    public Map<String, Object> getHourlySpendCurve(String campaignId, int days) {
        Map<String, Object> response = new HashMap<>();
        response.put("campaignId", campaignId);
        response.put("days", days);
        response.put("pacingMode", "ASAP");
        response.put("dailyData", List.of(
            Map.of(
                "date",          "2024-06-03",
                "totalSpend",    "$243.00",
                "budgetHit",     false,
                "peakSpendHour", "09:00–10:00 AM ($68.00)",
                "afternoonSpend","$82.00"
            ),
            Map.of(
                "date",          "2024-06-04",
                "totalSpend",    "$198.00",
                "budgetHit",     false,
                "peakSpendHour", "08:30–09:30 AM ($71.00)",
                "afternoonSpend","$65.00"
            ),
            Map.of(
                "date",          "2024-06-05",
                "totalSpend",    "$47.00",
                "budgetHit",     true,
                "budgetHitTime", "08:03 AM",
                "peakSpendHour", "07:45–08:03 AM ($47.00)",
                "afternoonSpend","$0.00 — budget exhausted"
            )
        ));
        response.put("diagnosis",    "ASAP pacing front-loads spend into morning peak hours. " +
                                      "Budget exhausted at 08:03 AM on Jun 5 — no delivery for remaining 16 hours.");
        response.put("fix",          "Change pacing to EVEN to distribute $500 budget evenly across 24 hours (~$20.83/hr).");
        return response;
    }

    // ── Pacing Settings ───────────────────────────────────────────────────────
    //
    // Maps to tool: getPacingSettings(campaignId)
    // Returns the configured pacing mode and budget structure.

    public Map<String, Object> getPacingSettings(String campaignId) {
        return Map.ofEntries(
            Map.entry("campaignId",      campaignId),
            Map.entry("pacingMode",      "ASAP"),
            Map.entry("dailyBudget",     "$500.00"),
            Map.entry("lifetimeBudget",  "$15000.00"),
            Map.entry("budgetType",      "DAILY"),
            Map.entry("resetTime",       "00:00 UTC"),
            Map.entry("availableModes",  List.of("ASAP", "EVEN", "AHEAD")),
            Map.entry("recommendation",  "Switch from ASAP to EVEN. " +
                                          "EVEN pacing targets $20.83/hr and prevents morning exhaustion.")
        );
    }

    // ── Performance Metrics ───────────────────────────────────────────────────
    //
    // Maps to tool: getPerformanceMetrics(campaignId, dateRange)
    // Gives Gemini context on historical performance before the issue started.

    public Map<String, Object> getPerformanceMetrics(String campaignId, String dateRange) {
        return Map.ofEntries(
            Map.entry("campaignId",    campaignId),
            Map.entry("dateRange",     dateRange),
            Map.entry("impressions",   "142500"),
            Map.entry("clicks",        "1283"),
            Map.entry("ctr",           "0.90%"),
            Map.entry("cpc",           "$0.82"),
            Map.entry("conversions",   "47"),
            Map.entry("cpa",           "$32.80"),
            Map.entry("roas",          "2.3x"),
            Map.entry("revenue",       "$3864.00"),
            Map.entry("spend",         "$1054.60"),
            Map.entry("avgFrequency",  "3.2"),
            Map.entry("reachUnique",   "44531"),
            Map.entry("note",          "Metrics captured before delivery stopped on Jun 5 at 08:03 AM. " +
                                        "Performance was strong — ROAS 2.3x above 2.0x target.")
        );
    }
}
