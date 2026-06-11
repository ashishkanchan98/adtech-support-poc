package com.adtech.agent.apis;

import org.springframework.stereotype.Component;
import java.util.Map;

@Component
public class ReportingApiClient {

    public Map<String, Object> getDSPReport(String campaignId, String startDate, String endDate) {
        return Map.of(
            "campaignId", campaignId,
            "startDate", startDate,
            "endDate", endDate,
            "dspImpressions", "1284500",
            "dspClicks", "11562",
            "dspSpend", "$1540.20"
        );
    }

    public Map<String, Object> getGAMReport(String lineItemId, String startDate, String endDate) {
        return Map.of(
            "lineItemId", lineItemId,
            "startDate", startDate,
            "endDate", endDate,
            "gamImpressions", "1197300",
            "gamClicks", "10804",
            "discrepancy", "6.8%",
            "note", "6.8% discrepancy within acceptable 10% threshold. Likely due to measurement timing differences."
        );
    }

    public Map<String, Object> getDiscrepancyLog(String campaignId) {
        return Map.of(
            "campaignId", campaignId,
            "historicalDiscrepancies", java.util.List.of(
                Map.of("date", "2024-06-01", "dsp", "420000", "thirdParty", "391000", "pct", "6.9%"),
                Map.of("date", "2024-06-02", "dsp", "398000", "thirdParty", "371000", "pct", "6.8%"),
                Map.of("date", "2024-06-03", "dsp", "466500", "thirdParty", "435000", "pct", "6.7%")
            ),
            "avgDiscrepancy", "6.8%",
            "threshold", "10%",
            "status", "WITHIN_ACCEPTABLE_RANGE"
        );
    }
}
