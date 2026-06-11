package com.adtech.agent.apis;

import org.springframework.stereotype.Component;
import java.util.Map;

@Component
public class FraudApiClient {

    public Map<String, Object> getClickLog(String campaignId, int hours) {
        return Map.of(
            "campaignId", campaignId,
            "lookbackHours", hours,
            "totalClicks", "4821",
            "suspiciousClicks", "1203",
            "suspiciousRate", "24.9%",
            "topSuspiciousIps", java.util.List.of("185.220.101.x/24 (Tor exit)", "192.42.116.x/24 (VPN)"),
            "clickPatterns", "Burst of 800 clicks in 3min window at 03:14 AM — bot signature"
        );
    }

    public Map<String, Object> getIVTReport(String campaignId, String vendor) {
        return Map.of(
            "campaignId", campaignId,
            "vendor", vendor,
            "sivtRate", "8.2%",
            "givtRate", "3.1%",
            "totalIvtRate", "11.3%",
            "topFraudDomains", java.util.List.of(
                Map.of("domain", "traffic-exchange.xyz", "ivtRate", "41%"),
                Map.of("domain", "click-network.biz", "ivtRate", "28%")
            ),
            "recommendation", "Block traffic-exchange.xyz and click-network.biz immediately"
        );
    }
}
