package com.processVisualisation.virtualKitchen.ai.platform.credit;

import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A user's AI credit balance. Kept as its own 1:1 document (keyed directly by the {@code User.id}) rather than fields
 * on {@code auth.model.User}, so high-frequency reserve/release traffic never contends with unrelated user-profile
 * writes. {@link CreditService} is the only writer; every mutation goes through an atomic MongoDB
 * {@code findAndModify} rather than a read-modify-write.
 * <p>
 * Credits never expire: a new account gets a one-time welcome grant, and from then on the balance only changes by
 * spending, purchases, refunds/disputes of purchases, and admin adjustments. Free and bought credits share one
 * balance; the ledger records where each came from.
 * <p>
 * Documents written before the move away from monthly cycles still carry {@code monthlyAllocation},
 * {@code cycleStart} and {@code cycleEnd}; they are simply ignored when read.
 */
@Data
@Document(collection = "user_ai_credits")
public class UserAiCredit {

    @Id
    private Long userId;

    /**
     * Credits currently spendable. {@link CreditService#reserve} never takes it below zero, but a refund or chargeback
     * of a purchase whose credits were already spent can: a negative balance blocks spending until it is paid off.
     */
    private int availableBalance;

    /** Sum of credits held by in-flight (reserved but not yet consumed/released) requests. */
    private int reservedBalance;

    /**
     * Reservation ids ({@link CreditReservation#transactionId()}) not yet consumed, released or settled. Finalizing a
     * reservation removes its id in the same atomic update that moves the credits, so a reservation can be finalized
     * only once however many callers race to do it. Bounded by the user's in-flight requests.
     */
    private List<String> openReservations = new ArrayList<>();

    /**
     * Idempotency refs of external credit changes already applied ({@code purchase:<id>}, {@code refund:<id>}, ...):
     * applying one adds its ref in the same atomic update, so a payment is credited exactly once.
     */
    private List<String> appliedPaymentRefs = new ArrayList<>();

    /** Total credits ever bought (before any refund), for reporting. */
    private int lifetimePurchasedCredits;

    /** The welcome grant this account was opened with. */
    private int signupGrant;

    @CreatedDate
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;
}
