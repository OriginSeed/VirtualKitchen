package com.processVisualisation.virtualKitchen.billing;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * A webhook delivery already processed, keyed by Razorpay's {@code x-razorpay-event-id} header: Razorpay retries
 * deliveries, and a repeat is acknowledged without being processed again. Kept 90 days (TTL index).
 */
@Data
@Document(collection = "razorpay_webhook_events")
public class RazorpayWebhookEvent {

    /** The {@code x-razorpay-event-id} header. */
    @Id
    private String eventId;

    private String event;

    @Indexed(expireAfter = "90d")
    private Instant receivedAt;

    private Instant processedAt;

    /** What processing did, e.g. {@code credited}, {@code ignored}, {@code reversed}. */
    private String outcome;
}
