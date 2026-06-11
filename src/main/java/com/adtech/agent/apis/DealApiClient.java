package com.adtech.agent.apis;

import org.springframework.stereotype.Component;
import java.util.Map;

@Component
public class DealApiClient {

    public Map<String, Object> getDealStatus(String dealId) {
        return Map.of(
            "dealId", dealId,
            "dealType", "PMP",
            "sspActivationStatus", "ACTIVE",
            "dspActivationStatus", "ACTIVE",
            "flightStart", "2024-06-01",
            "flightEnd", "2024-07-31",
            "fixedPrice", "$4.50 CPM",
            "estimatedDailyImpressions", "500000"
        );
    }

    public Map<String, Object> getBidStream(String dealId, int hours) {
        return Map.of(
            "dealId", dealId,
            "lookbackHours", hours,
            "bidRequestsReceived", "0",
            "bidResponsesSent", "0",
            "winRate", "N/A",
            "note", "Zero bid requests indicate seat ID mismatch or deal not propagated to DSP"
        );
    }

    public Map<String, Object> getSeatMapping(String dealId) {
        return Map.of(
            "dealId", dealId,
            "buyerSeatIdOnDeal", "seat-adtech-001",
            "dspRegisteredSeatId", "ADTECH-001",
            "mismatchDetected", true,
            "detail", "Case mismatch: SSP has 'seat-adtech-001', DSP registered as 'ADTECH-001'. SSP is case-sensitive."
        );
    }
}
