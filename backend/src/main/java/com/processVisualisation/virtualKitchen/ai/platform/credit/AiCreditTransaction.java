package com.processVisualisation.virtualKitchen.ai.platform.credit;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import com.processVisualisation.virtualKitchen.ai.platform.usage.AiUsageSummary;
import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * Append-only audit ledger entry recorded alongside every {@link
 * UserAiCredit} balance mutation. The balance document is always the fast-path
 * source of truth for "can this user spend right now"; if a ledger write ever
 * fails after its paired balance write succeeded, only this audit trail is
 * incomplete, not the balance itself (see {@link CreditService}).
 */
@Data
@Document(collection = "ai_credit_transactions")
// A user's history, newest first.
@CompoundIndex(name = "user_created_idx", def = "{'userId': 1, 'createdAt': -1}")
public class AiCreditTransaction {

    @Id
    private String id;

    @Indexed
    private Long userId;

    /** Correlates this entry back to the {@code AiRequestJob} that caused it, if any. */
    @Indexed
    private String requestId;

    private CreditTransactionType type;

    /**
     * Signed change to the available balance: RESERVE carries the debit (negative), CONSUME is 0 (it only turns the
     * hold into a charge), RELEASE is the refund (positive). Grants and purchases are positive, reversals negative,
     * admin adjustments either.
     */
    private int amount;

    private int balanceAfter;
    private AiCapability capability;
    private String modelKey;
    private ModelTier tier;

    /** The quality level charged (LOW / MEDIUM / HIGH), or null for a direct model choice and admin adjustments. */
    private com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel qualityLevel;

    /** On CONSUME / RELEASE entries: the id of the RESERVE entry they settle. */
    private String reservationId;

    /**
     * Makes an entry write-once: {@code signup:<userId>}, {@code purchase:<purchaseId>}, {@code refund:<refundId>},
     * and so on. Null for entries that need no such guard.
     */
    @Indexed(unique = true, sparse = true)
    private String idempotencyKey;

    /** What an external change belongs to (the credit purchase id), or null. */
    @Indexed(sparse = true)
    private String referenceId;

    /**
     * On RESERVE entries: true when the reservation is tracked in {@link UserAiCredit#getOpenReservations()}. Older
     * reservations are finalized once by setting {@link #finalizedAt} instead.
     */
    private Boolean tracked;

    /** On untracked (older) RESERVE entries: when the reservation was consumed or released. */
    private LocalDateTime finalizedAt;

    /**
     * Provider token usage of the request this CONSUME/RELEASE settles (a released request still spent tokens with
     * the provider). Null for entries not tied to a provider call (RESERVE, grants, adjustments).
     */
    private AiUsageSummary usage;

    /** Estimated provider cost in USD of that request (same value as {@code usage.estimatedCostUsd}), for direct querying. */
    private Double estimatedCostUsd;

    @CreatedDate
    private LocalDateTime createdAt;
}
