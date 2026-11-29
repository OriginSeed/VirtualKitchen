package com.processVisualisation.virtualKitchen.billing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayClient;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayPayment;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpaySignatures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/**
 * Processes Razorpay webhooks. The signature over the exact raw body is checked before anything is parsed; each
 * delivery is processed at most once per {@code x-razorpay-event-id} (and every action is idempotent anyway, so a
 * delivery without the header, or a redelivery after a crash, is harmless).
 * <p>
 * Events handled:
 * <ul>
 *   <li>{@code payment.captured}, {@code order.paid}: fulfil the purchase that opened the order;</li>
 *   <li>{@code payment.failed}: logged only — the order stays payable, the user may retry in Checkout;</li>
 *   <li>{@code refund.processed}: take back the refunded share of the credits;</li>
 *   <li>{@code payment.dispute.created} / {@code .lost}: take back the disputed share (once per dispute);
 *       {@code payment.dispute.won}: give it back.</li>
 * </ul>
 */
@Service
public class RazorpayWebhookService {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** How a delivery was handled; {@link #REJECTED} is the only one answered with an error. */
    public enum Result { PROCESSED, DUPLICATE, IGNORED, REJECTED }

    private final CreditPurchaseService purchases;
    private final RazorpayWebhookEventRepository events;
    private final BillingProperties properties;
    private final RazorpayClient razorpay;

    public RazorpayWebhookService(CreditPurchaseService purchases, RazorpayWebhookEventRepository events,
                                  BillingProperties properties, RazorpayClient razorpay) {
        this.purchases = purchases;
        this.events = events;
        this.properties = properties;
        this.razorpay = razorpay;
    }

    /**
     * @param rawBody   the request body exactly as received (the signature covers these bytes)
     * @param signature the {@code X-Razorpay-Signature} header
     * @param eventId   the {@code x-razorpay-event-id} header, or null
     */
    public Result handle(String rawBody, String signature, String eventId) {
        String secret = properties.getRazorpay().getWebhookSecret();
        if (secret == null || secret.isBlank()) {
            log.error("event=billing_webhook_rejected reason=no_webhook_secret_configured");
            return Result.REJECTED;
        }
        if (!RazorpaySignatures.verifyWebhook(rawBody, signature, secret)) {
            log.warn("event=billing_webhook_rejected reason=bad_signature eventId={}", eventId);
            return Result.REJECTED;
        }
        if (eventId != null && events.existsById(eventId)) {
            log.info("event=billing_webhook_duplicate eventId={}", eventId);
            return Result.DUPLICATE;
        }

        JsonNode root;
        try {
            root = JSON.readTree(rawBody);
        } catch (JsonProcessingException e) {
            log.warn("event=billing_webhook_rejected reason=unparseable eventId={}", eventId);
            return Result.REJECTED;
        }
        String event = root.path("event").asText("");
        JsonNode payload = root.path("payload");

        // Errors propagate (the controller answers 500) so Razorpay redelivers; nothing is recorded as processed.
        String outcome = switch (event) {
            case "payment.captured", "order.paid" -> onCaptured(payload);
            case "payment.failed" -> onFailed(payload);
            case "refund.processed" -> onRefund(payload);
            case "payment.dispute.created", "payment.dispute.lost" -> onDispute(payload, false);
            case "payment.dispute.won" -> onDispute(payload, true);
            default -> "ignored";
        };
        log.info("event=billing_webhook_processed webhookEvent={} eventId={} outcome={}", event, eventId, outcome);

        if (eventId != null) {
            RazorpayWebhookEvent record = new RazorpayWebhookEvent();
            record.setEventId(eventId);
            record.setEvent(event);
            record.setReceivedAt(Instant.now());
            record.setProcessedAt(Instant.now());
            record.setOutcome(outcome);
            events.save(record);
        }
        return "ignored".equals(outcome) ? Result.IGNORED : Result.PROCESSED;
    }

    private String onCaptured(JsonNode payload) {
        RazorpayPayment payment = RazorpayClient.toPayment(payload.path("payment").path("entity"));
        Optional<CreditPurchase> purchase = purchases.findByOrderId(payment.orderId());
        if (purchase.isEmpty()) {
            return "unknown_order";
        }
        if (!payment.isCaptured()) {
            // order.paid can carry a payment whose status field lags; confirm with Razorpay.
            payment = razorpay.fetchPayment(payment.id());
        }
        try {
            CreditPurchase result = purchases.fulfil(purchase.get(), payment);
            return "status:" + result.getStatus();
        } catch (BillingException rejected) {
            // A payment that can't pay for this order (wrong amount, say): retrying won't change that.
            return "payment_rejected";
        }
    }

    private String onFailed(JsonNode payload) {
        JsonNode entity = payload.path("payment").path("entity");
        log.info("event=billing_payment_failed orderId={} paymentId={} errorCode={}",
                entity.path("order_id").asText(null), entity.path("id").asText(null),
                entity.path("error_code").asText(null));
        return "logged";
    }

    private String onRefund(JsonNode payload) {
        JsonNode refund = payload.path("refund").path("entity");
        String refundId = refund.path("id").asText(null);
        String paymentId = refund.path("payment_id").asText(null);
        long amount = refund.path("amount").asLong(0);
        if (refundId == null) {
            return "ignored";
        }
        Optional<CreditPurchase> purchase = purchases.findByPaymentId(paymentId)
                .or(() -> purchases.findByOrderId(payload.path("payment").path("entity").path("order_id").asText(null)));
        if (purchase.isEmpty()) {
            return "unknown_payment";
        }
        purchases.reverse(purchase.get(), "refund:" + refundId, amount, false);
        return "reversed";
    }

    private String onDispute(JsonNode payload, boolean won) {
        JsonNode dispute = payload.path("dispute").path("entity");
        String disputeId = dispute.path("id").asText(null);
        String paymentId = dispute.path("payment_id").asText(null);
        long amount = dispute.path("amount").asLong(0);
        if (disputeId == null) {
            return "ignored";
        }
        Optional<CreditPurchase> purchase = purchases.findByPaymentId(paymentId)
                .or(() -> purchases.findByOrderId(payload.path("payment").path("entity").path("order_id").asText(null)));
        if (purchase.isEmpty()) {
            return "unknown_payment";
        }
        if (won) {
            purchases.reinstateDispute(purchase.get(), disputeId, amount);
            return "reinstated";
        }
        // created and lost share one ref, so a lost dispute after its created event takes nothing more.
        purchases.reverse(purchase.get(), "dispute:" + disputeId, amount, true);
        return "reversed";
    }
}
