package com.processVisualisation.virtualKitchen.billing.razorpay;

/**
 * The fields of a Razorpay payment entity this app relies on.
 *
 * @param status  {@code created}, {@code authorized}, {@code captured}, {@code refunded} or {@code failed}
 * @param amount  in paise
 */
public record RazorpayPayment(String id, String orderId, String status, long amount, String currency) {

    public boolean isCaptured() {
        return "captured".equals(status);
    }
}
