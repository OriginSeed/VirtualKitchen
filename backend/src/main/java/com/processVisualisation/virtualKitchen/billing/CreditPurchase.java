package com.processVisualisation.virtualKitchen.billing;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * One attempt to buy a credit pack, from the Razorpay order to the credits landing (and any refund or chargeback).
 * The pack's credits and price are copied here when the order is created, so later price changes never affect it.
 * Status changes are conditional {@code findAndModify} updates, never read-modify-write.
 */
@Data
@Document(collection = "credit_purchases")
@CompoundIndex(name = "status_created_idx", def = "{'status': 1, 'createdAt': 1}")
@CompoundIndex(name = "user_created_idx", def = "{'userId': 1, 'createdAt': -1}")
public class CreditPurchase {

    @Id
    private String id;

    private Long userId;

    private String packId;
    private String packLabel;
    private int credits;
    private long amountPaise;
    private String currency;

    /** Set once the Razorpay order is created; null only for an order whose creation failed. */
    @Indexed(unique = true, sparse = true)
    private String razorpayOrderId;

    /** The captured payment that paid for it. */
    @Indexed(unique = true, sparse = true)
    private String razorpayPaymentId;

    private CreditPurchaseStatus status;

    /** Paise refunded so far, and the credits taken back for refunds and disputes. */
    private long refundedPaise;
    private int reversedCredits;

    private Instant createdAt;
    private Instant updatedAt;
    private Instant paidAt;
    private Instant creditedAt;
}
