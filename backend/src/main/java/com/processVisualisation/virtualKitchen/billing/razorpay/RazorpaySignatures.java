package com.processVisualisation.virtualKitchen.billing.razorpay;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Razorpay's HMAC-SHA256 signatures, checked with the JDK only (no gateway SDK):
 * <ul>
 *   <li>Checkout success callback: {@code hex(HMAC_SHA256(key_secret, order_id + "|" + payment_id))}.</li>
 *   <li>Webhook: {@code hex(HMAC_SHA256(webhook_secret, raw request body))} in {@code X-Razorpay-Signature}.</li>
 * </ul>
 * Comparison is constant-time, so a forged signature can't be guessed byte by byte from response timing.
 */
public final class RazorpaySignatures {

    private RazorpaySignatures() {
    }

    /** Whether {@code signature} is Razorpay's signature of a checkout payment for {@code orderId}. */
    public static boolean verifyPayment(String orderId, String paymentId, String signature, String keySecret) {
        if (isBlank(orderId) || isBlank(paymentId)) {
            return false;
        }
        return matches(orderId + "|" + paymentId, signature, keySecret);
    }

    /** Whether {@code signature} is Razorpay's signature of the exact webhook body bytes received. */
    public static boolean verifyWebhook(String rawBody, String signature, String webhookSecret) {
        if (rawBody == null) {
            return false;
        }
        return matches(rawBody, signature, webhookSecret);
    }

    /** {@code hex(HMAC_SHA256(secret, payload))}. */
    static String hmacHex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    private static boolean matches(String payload, String signature, String secret) {
        if (isBlank(signature) || isBlank(secret)) {
            return false;
        }
        byte[] expected = hmacHex(payload, secret).getBytes(StandardCharsets.US_ASCII);
        byte[] actual = signature.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
