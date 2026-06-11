package com.adtech.agent.apis;

import org.springframework.stereotype.Component;
import java.util.Map;

@Component
public class PixelApiClient {

    public Map<String, Object> getFireLog(String pixelId, int hours) {
        return Map.of(
            "pixelId", pixelId,
            "lookbackHours", hours,
            "totalFires", "1847",
            "uniqueUsers", "1203",
            "eventTypes", java.util.Map.of("purchase", 412, "add_to_cart", 893, "page_view", 542),
            "topUserAgents", java.util.List.of("Safari/17.0 (ITP active)", "Chrome/124", "Firefox/125"),
            "lastFire", "2024-06-05T11:58:00Z"
        );
    }

    public Map<String, Object> getAttributionWindow(String campaignId) {
        return Map.of(
            "campaignId", campaignId,
            "clickThroughWindowDays", "30",
            "viewThroughWindowDays", "1",
            "attributionModel", "LAST_CLICK",
            "note", "30-day click window may overcredit given ITP 7-day limit"
        );
    }

    public Map<String, Object> getMatchRate(String pixelId) {
        return Map.of(
            "pixelId", pixelId,
            "cookieMatchRate", "14%",
            "deviceMatchRate", "31%",
            "overallMatchRate", "18%",
            "itpImpact", "HIGH",
            "safariFraction", "52%",
            "recommendation", "Match rate below 20% — ITP severely impacting attribution. Implement server-side tracking."
        );
    }
}
