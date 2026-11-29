package com.processVisualisation.virtualKitchen.billing;

/**
 * Where a credit purchase stands. The happy path is CREATED → PAID → CREDITED; reversals move a credited purchase to
 * PARTIALLY_REFUNDED, REFUNDED or DISPUTED.
 */
public enum CreditPurchaseStatus {
    /** A Razorpay order exists; no captured payment seen yet. */
    CREATED,
    /** A captured payment was verified with Razorpay; the credits are being added. */
    PAID,
    /** The credits were added to the user's balance. */
    CREDITED,
    /** No payment arrived before the order expired. */
    EXPIRED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    /** A chargeback is open (or was lost); its credits were taken back. */
    DISPUTED
}
