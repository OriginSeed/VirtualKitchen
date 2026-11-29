package com.processVisualisation.virtualKitchen.ai.platform.credit;

/** The kind of change recorded against a {@link UserAiCredit} balance in the append-only ledger. */
public enum CreditTransactionType {
    RESERVE,
    CONSUME,
    RELEASE,
    /** Legacy: monthly cycle grants, written before credits became a one-time grant plus purchases. */
    MONTHLY_GRANT,
    ADMIN_ADJUSTMENT,
    /** The one-time welcome grant a new account opens with. */
    SIGNUP_GRANT,
    /** Credits bought through the payment gateway. */
    PURCHASE,
    /** Credits taken back because a purchase was refunded or disputed. */
    PURCHASE_REVERSAL,
    /** Credits given back after a dispute was decided in the merchant's favour. */
    DISPUTE_REINSTATE
}
