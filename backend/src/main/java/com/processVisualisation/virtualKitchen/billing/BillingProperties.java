package com.processVisualisation.virtualKitchen.billing;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Credit purchase settings ({@code billing.*}, see {@code config/billing.properties}). */
@Data
@Component
@ConfigurationProperties(prefix = "billing")
public class BillingProperties {

    private Razorpay razorpay = new Razorpay();

    /** Unpaid orders one user may open per hour; slows card testing and order spam. */
    private int maxOpenOrdersPerHour = 5;

    private long reconcileIntervalMs = 300_000L;
    /** Orders younger than this are left to the browser callback and the webhook. */
    private long reconcileMinAgeMs = 600_000L;
    /** Orders still unpaid after this long are marked EXPIRED. */
    private long orderExpiryMs = 86_400_000L;

    /** The configured packs: the baseline the admin "Credit packs" section edits. */
    private List<Pack> packs = new ArrayList<>();

    @Data
    public static class Razorpay {
        private String keyId = "";
        /** Never logged or sent to the browser. */
        private String keySecret = "";
        /** Never logged. */
        private String webhookSecret = "";
        private String baseUrl = "https://api.razorpay.com";
        private long timeoutMs = 15_000L;
        private String merchantName = "OriginSeed";

        /** Whether orders can be created: both API credentials are set. */
        public boolean isConfigured() {
            return keyId != null && !keyId.isBlank() && keySecret != null && !keySecret.isBlank();
        }

        public boolean isTestMode() {
            return keyId != null && keyId.startsWith("rzp_test_");
        }

        @Override
        public String toString() {
            return "Razorpay{keyId=" + keyId + ", baseUrl=" + baseUrl + ", configured=" + isConfigured() + "}";
        }
    }

    @Data
    public static class Pack {
        private String id;
        private String label;
        private int credits;
        private long pricePaise;
        private boolean enabled = true;
    }
}
