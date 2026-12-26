package com.processVisualisation.virtualKitchen.ai.platform.credit;

import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import com.processVisualisation.virtualKitchen.ai.platform.usage.AiUsageSummary;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.Predicate;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Owns every mutation of a user's AI credit balance. Every mutation is a single atomic MongoDB {@code findAndModify}
 * rather than a read-then-write, so concurrent callers can never together push a user's balance negative: the balance
 * check ({@code availableBalance >= cost}) and the decrement happen as one indivisible document operation.
 * <p>
 * <b>Exactly-once finalization.</b> {@link #reserve} records the reservation's id in
 * {@link UserAiCredit#getOpenReservations()} in the same update that holds the credits. {@link #consume},
 * {@link #release} and {@link #settle} only match while that id is still open and remove it in the same update that
 * moves the credits, so when a worker and the stale-job reconciler race to finalize one reservation, exactly one of
 * them changes the balance and the other is a logged no-op.
 * <p>
 * <b>Exactly-once external credits.</b> {@link #applyExternalCredit} (purchases, refunds, disputes) does the same with
 * {@link UserAiCredit#getAppliedPaymentRefs()}.
 * <p>
 * The balance mutation and its audit-ledger entry are two separate writes. If the ledger write fails after the balance
 * write succeeds, {@link UserAiCredit} — the source of truth for "can this user spend right now" — is still correct;
 * only the audit trail is missing an entry. Keyed ledger entries ({@code idempotencyKey}) are safe to rewrite: a
 * duplicate is ignored.
 */
@Service
public class CreditService {

    private static final Logger log = LoggerFactory.getLogger(CreditService.class);

    private final MongoTemplate mongoTemplate;
    private final AiCreditProperties creditProperties;
    private final AiCreditTransactionRepository transactionRepository;

    public CreditService(
            MongoTemplate mongoTemplate,
            AiCreditProperties creditProperties,
            AiCreditTransactionRepository transactionRepository
    ) {
        this.mongoTemplate = mongoTemplate;
        this.creditProperties = creditProperties;
        this.transactionRepository = transactionRepository;
    }

    /**
     * Attempts to atomically reserve {@code cost} credits for {@code userId}.
     * A zero-cost reservation (open-source models) always succeeds without
     * touching the ledger or balance at all.
     *
     * @return the reservation if the user had enough available balance, or
     *         empty if they did not (the caller should fall back to another model)
     */
    public Optional<CreditReservation> reserve(Long userId, int cost, AiCapability capability, String modelKey) {
        return reserve(userId, cost, capability, modelKey, null, null);
    }

    /**
     * {@link #reserve(Long, int, AiCapability, String)}, recording the model's tier and the quality level charged
     * on this reservation's ledger entries.
     */
    public Optional<CreditReservation> reserve(Long userId, int cost, AiCapability capability, String modelKey,
                                               ModelTier tier, QualityLevel qualityLevel) {
        if (cost <= 0) {
            return Optional.of(new CreditReservation(null, 0, capability, modelKey, tier, qualityLevel));
        }

        ensureAccount(userId);

        // The reservation id is fixed up front so the balance update can record it as open; the RESERVE ledger
        // entry reuses it as its own id, keeping "transactionId = the RESERVE entry" true.
        String reservationId = new ObjectId().toHexString();
        Query query = Query.query(where("_id").is(userId).and("availableBalance").gte(cost));
        Update update = new Update().inc("availableBalance", -cost).inc("reservedBalance", cost)
                .addToSet("openReservations", reservationId);

        UserAiCredit updated = mongoTemplate.findAndModify(
                query, update, FindAndModifyOptions.options().returnNew(true), UserAiCredit.class);

        if (updated == null) {
            return Optional.empty();
        }

        CreditReservation reservation = new CreditReservation(reservationId, cost, capability, modelKey, tier,
                qualityLevel);
        appendLedger(reservationId, userId, CreditTransactionType.RESERVE, -cost, updated.getAvailableBalance(),
                reservation, null, null, null, null);
        return Optional.of(reservation);
    }

    /**
     * Settles a reservation that covered several requests (a credit bundle): keeps {@code consumed} credits as the
     * charge and refunds the rest, in one atomic update. A reservation already finalized is left alone.
     *
     * @param consumed credits to keep, clamped to {@code 0..reservation.cost()}
     */
    public void settle(Long userId, CreditReservation reservation, int consumed, String requestId) {
        if (reservation == null || reservation.cost() <= 0) {
            return;
        }
        int keep = Math.max(0, Math.min(reservation.cost(), consumed));
        int refund = reservation.cost() - keep;
        UserAiCredit updated = finalizeReservation(userId, reservation, refund, "settle");
        if (updated == null) {
            return;
        }
        if (keep > 0) {
            appendLedger(null, userId, CreditTransactionType.CONSUME, 0, updated.getAvailableBalance(), reservation,
                    requestId, null, null, null);
        }
        if (refund > 0) {
            appendLedger(null, userId, CreditTransactionType.RELEASE, refund, updated.getAvailableBalance(),
                    reservation, requestId, null, null, null);
        }
    }

    /**
     * Finalizes a reservation as a permanent charge once the request completed successfully. A reservation already
     * finalized (released by the stale-job reconciler, say) is left alone.
     *
     * @param usage the request's provider token usage and estimated cost, recorded on the ledger entry (may be null)
     */
    public void consume(Long userId, CreditReservation reservation, String requestId, AiUsageSummary usage) {
        if (reservation == null || reservation.cost() <= 0) {
            return;
        }
        UserAiCredit updated = finalizeReservation(userId, reservation, 0, "consume");
        if (updated != null) {
            appendLedger(null, userId, CreditTransactionType.CONSUME, 0, updated.getAvailableBalance(), reservation,
                    requestId, usage, null, null);
        }
    }

    /**
     * Refunds a reservation when the request failed, timed out, or was cancelled before finishing. A reservation
     * already finalized is left alone, so a refund can never be paid twice.
     *
     * @param usage tokens the failed request still spent with the provider, recorded on the ledger entry (may be null)
     */
    public void release(Long userId, CreditReservation reservation, String requestId, AiUsageSummary usage) {
        if (reservation == null || reservation.cost() <= 0) {
            return;
        }
        UserAiCredit updated = finalizeReservation(userId, reservation, reservation.cost(), "release");
        if (updated != null) {
            appendLedger(null, userId, CreditTransactionType.RELEASE, reservation.cost(),
                    updated.getAvailableBalance(), reservation, requestId, usage, null, null);
        }
    }

    /**
     * Refunds credits held since before {@code olderThan} by nothing that is still running (a request or bundle whose
     * own record was lost, say), so a hold can never last forever.
     *
     * @param inUse whether something still running holds the reservation with this id
     * @return how many reservations were released
     */
    public int releaseAbandoned(Instant olderThan, Predicate<String> inUse) {
        int released = 0;
        for (UserAiCredit account : mongoTemplate.find(Query.query(where("openReservations.0").exists(true)), UserAiCredit.class)) {
            for (String reservationId : account.getOpenReservations()) {
                // The id carries the time it was made.
                if (!ObjectId.isValid(reservationId) || !new ObjectId(reservationId).getDate().toInstant().isBefore(olderThan)
                        || inUse.test(reservationId)) {
                    continue;
                }
                AiCreditTransaction reserve = transactionRepository.findById(reservationId).orElse(null);
                if (reserve == null || reserve.getAmount() >= 0) {
                    log.warn("event=ai_credit_abandoned_hold_unknown userId={} reservationId={}", account.getUserId(), reservationId);
                    continue;
                }
                release(account.getUserId(), new CreditReservation(reservationId, -reserve.getAmount(), reserve.getCapability(),
                        reserve.getModelKey(), reserve.getTier(), reserve.getQualityLevel()), "abandoned", null);
                released++;
            }
        }
        return released;
    }

    /**
     * Moves a reservation's credits out of {@code reservedBalance}, refunding {@code refund} of them to the available
     * balance, only while the reservation is still open; closes it in the same update.
     *
     * @return the updated account, or null if the reservation was already finalized (nothing changed)
     */
    private UserAiCredit finalizeReservation(Long userId, CreditReservation reservation, int refund, String action) {
        String reservationId = reservation.transactionId();
        Update update = new Update().inc("availableBalance", refund).inc("reservedBalance", -reservation.cost());
        if (reservationId == null) {
            // Cannot be tracked (should not happen for a paid reservation): apply it unguarded, as before.
            log.warn("event=ai_credit_untracked_reservation userId={} action={} cost={}",
                    userId, action, reservation.cost());
            return mongoTemplate.findAndModify(Query.query(where("_id").is(userId)), update,
                    FindAndModifyOptions.options().returnNew(true), UserAiCredit.class);
        }

        UserAiCredit updated = mongoTemplate.findAndModify(
                Query.query(where("_id").is(userId).and("openReservations").is(reservationId)),
                update.pull("openReservations", reservationId),
                FindAndModifyOptions.options().returnNew(true),
                UserAiCredit.class);
        if (updated != null) {
            return updated;
        }
        if (claimLegacyReservation(reservationId)) {
            // Held before reservations were tracked on the account: its RESERVE entry was claimed instead.
            return mongoTemplate.findAndModify(Query.query(where("_id").is(userId)),
                    new Update().inc("availableBalance", refund).inc("reservedBalance", -reservation.cost()),
                    FindAndModifyOptions.options().returnNew(true), UserAiCredit.class);
        }
        log.info("event=ai_credit_reservation_already_final userId={} reservationId={} action={}",
                userId, reservationId, action);
        return null;
    }

    /**
     * A reservation made before {@link UserAiCredit#getOpenReservations()} existed is finalized at most once by
     * claiming its RESERVE ledger entry. Reservations made since are marked {@code tracked} and never take this path.
     */
    private boolean claimLegacyReservation(String reservationId) {
        AiCreditTransaction claimed = mongoTemplate.findAndModify(
                Query.query(where("_id").is(reservationId)
                        .and("type").is(CreditTransactionType.RESERVE)
                        .and("tracked").ne(true)
                        .and("finalizedAt").exists(false)),
                new Update().set("finalizedAt", LocalDateTime.now()),
                FindAndModifyOptions.options().returnNew(true),
                AiCreditTransaction.class);
        return claimed != null;
    }

    /**
     * Applies a credit change that comes from outside the AI request flow — a purchase, a refund or dispute of one,
     * or a dispute reinstatement — exactly once per {@code ref}. Negative amounts may take the balance below zero
     * (credits already spent are clawed back as a debt that blocks further spending).
     *
     * @param ref         the change's idempotency ref, e.g. {@code purchase:<purchaseId>} or {@code refund:<refundId>}
     * @param amount      signed credits to add
     * @param type        the ledger type recorded
     * @param referenceId what the change belongs to (the purchase id), recorded on the ledger entry
     * @return true if this call applied the change, false if it had already been applied
     */
    public boolean applyExternalCredit(Long userId, String ref, int amount, CreditTransactionType type,
                                       String referenceId) {
        ensureAccount(userId);
        Update update = new Update().inc("availableBalance", amount).addToSet("appliedPaymentRefs", ref);
        if (type == CreditTransactionType.PURCHASE && amount > 0) {
            update.inc("lifetimePurchasedCredits", amount);
        }
        UserAiCredit updated = mongoTemplate.findAndModify(
                Query.query(where("_id").is(userId).and("appliedPaymentRefs").ne(ref)),
                update, FindAndModifyOptions.options().returnNew(true), UserAiCredit.class);

        boolean applied = updated != null;
        int balanceAfter = applied ? updated.getAvailableBalance() : currentBalance(userId);
        // Written on every call: a retry after a failed ledger write fills the gap; a duplicate is ignored.
        appendLedger(null, userId, type, amount, balanceAfter, null, null, null, ref, referenceId);
        if (applied) {
            log.info("event=ai_credits_external_applied userId={} type={} amount={} ref={} availableBalance={}",
                    userId, type, amount, ref, balanceAfter);
        }
        return applied;
    }

    /** Reads the current balance, lazily provisioning a new account (with its welcome grant) if none exists yet. */
    public UserAiCredit getOrCreateAccount(Long userId) {
        return ensureAccount(userId);
    }

    /** The user's account as it is, or empty when they have none yet. Unlike {@link #getOrCreateAccount}, never opens one. */
    public Optional<UserAiCredit> findAccount(Long userId) {
        return Optional.ofNullable(mongoTemplate.findOne(Query.query(where("_id").is(userId)), UserAiCredit.class));
    }

    /** The latest entries that changed the user's balance (a finished charge changes nothing: its hold already did). */
    public java.util.List<AiCreditTransaction> recentBalanceChanges(Long userId, int limit) {
        return transactionRepository.findByUserIdAndAmountNotOrderByCreatedAtDesc(
                userId, 0, org.springframework.data.domain.PageRequest.of(0, limit));
    }

    public java.util.List<AiCreditTransaction> getHistory(Long userId) {
        return transactionRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /**
     * Admin-only manual balance adjustment (grant or deduction), applied atomically and always
     * ledgered as {@link CreditTransactionType#ADMIN_ADJUSTMENT} — never a raw balance write.
     *
     * @param amount    signed amount to add (positive) or deduct (negative)
     * @param requestId the same for a change that is sent again, which is then not made twice; null to always make it
     * @return the updated account, or empty if a deduction would have pushed the balance negative
     */
    public Optional<UserAiCredit> adjust(Long userId, int amount, String requestId) {
        UserAiCredit before = ensureAccount(userId);
        String ref = requestId == null || requestId.isBlank() ? null : "adjustment:" + requestId;
        if (ref != null && before.getAppliedPaymentRefs().contains(ref)) {
            return Optional.of(before);
        }
        int minRequiredBalance = amount < 0 ? -amount : 0;

        Query query = Query.query(where("_id").is(userId).and("availableBalance").gte(minRequiredBalance));
        Update update = new Update().inc("availableBalance", amount);
        if (ref != null) {
            query.addCriteria(where("appliedPaymentRefs").ne(ref));
            update.addToSet("appliedPaymentRefs", ref);
        }

        UserAiCredit updated = mongoTemplate.findAndModify(
                query, update, FindAndModifyOptions.options().returnNew(true), UserAiCredit.class);

        if (updated == null) {
            Optional<UserAiCredit> now = findAccount(userId);
            if (ref != null && now.isPresent() && now.get().getAppliedPaymentRefs().contains(ref)) {
                return now; // the same request, sent twice at once
            }
            log.warn("event=ai_credits_grant_rejected targetUserId={} amount={} reason=insufficient_balance", userId, amount);
            return Optional.empty();
        }
        appendLedger(null, userId, CreditTransactionType.ADMIN_ADJUSTMENT, amount, updated.getAvailableBalance(),
                null, null, null, ref, null);
        log.info("event=ai_credits_granted targetUserId={} amount={} availableBalance={}",
                userId, amount, updated.getAvailableBalance());
        return Optional.of(updated);
    }

    /**
     * Ensures a {@link UserAiCredit} document exists for {@code userId}, opening it with the one-time welcome grant if
     * absent. A single atomic upsert ({@code $setOnInsert} only), so concurrent first-time callers never create two
     * documents or grant twice: the upsert that inserted is the only one that sees no previous document, and only it
     * writes the {@code SIGNUP_GRANT} ledger entry (itself keyed by user, so it can't be duplicated either).
     */
    private UserAiCredit ensureAccount(Long userId) {
        int grant = Math.max(0, creditProperties.getSignupGrant());
        LocalDateTime now = LocalDateTime.now();

        Query query = Query.query(where("_id").is(userId));
        Update update = new Update()
                .setOnInsert("_id", userId)
                .setOnInsert("availableBalance", grant)
                .setOnInsert("reservedBalance", 0)
                .setOnInsert("signupGrant", grant)
                .setOnInsert("lifetimePurchasedCredits", 0)
                .setOnInsert("createdAt", now)
                .setOnInsert("updatedAt", now);

        UserAiCredit previous = mongoTemplate.findAndModify(
                query, update,
                FindAndModifyOptions.options().returnNew(false).upsert(true),
                UserAiCredit.class);
        if (previous != null) {
            return previous;
        }

        UserAiCredit created = mongoTemplate.findOne(query, UserAiCredit.class);
        if (grant > 0) {
            appendLedger(null, userId, CreditTransactionType.SIGNUP_GRANT, grant,
                    created != null ? created.getAvailableBalance() : grant, null, null, null,
                    "signup:" + userId, null);
            log.info("event=ai_credits_signup_granted userId={} amount={}", userId, grant);
        }
        return created;
    }

    private int currentBalance(Long userId) {
        UserAiCredit current = mongoTemplate.findOne(Query.query(where("_id").is(userId)), UserAiCredit.class);
        return current != null ? current.getAvailableBalance() : 0;
    }

    /**
     * @param id             the entry's id, or null to generate one
     * @param idempotencyKey makes the entry write-once: a second write with the same key is ignored (may be null)
     */
    private String appendLedger(String id, Long userId, CreditTransactionType type, int amount, int balanceAfter,
                                CreditReservation reservation, String requestId, AiUsageSummary usage,
                                String idempotencyKey, String referenceId) {
        AiCreditTransaction tx = new AiCreditTransaction();
        tx.setId(id);
        tx.setUserId(userId);
        tx.setRequestId(requestId);
        tx.setType(type);
        tx.setAmount(amount);
        tx.setBalanceAfter(balanceAfter);
        tx.setIdempotencyKey(idempotencyKey);
        tx.setReferenceId(referenceId);
        if (reservation != null) {
            tx.setCapability(reservation.capability());
            tx.setModelKey(reservation.modelKey());
            tx.setTier(reservation.tier());
            tx.setQualityLevel(reservation.qualityLevel());
            // Ties CONSUME / RELEASE back to their RESERVE entry.
            tx.setReservationId(reservation.transactionId());
        }
        if (type == CreditTransactionType.RESERVE) {
            tx.setTracked(true);
        }
        tx.setUsage(usage);
        tx.setEstimatedCostUsd(usage != null ? usage.estimatedCostUsd() : null);
        tx.setCreatedAt(LocalDateTime.now());
        try {
            AiCreditTransaction saved = transactionRepository.save(tx);
            return saved != null ? saved.getId() : id;
        } catch (DuplicateKeyException duplicate) {
            log.debug("event=ai_credit_ledger_duplicate userId={} type={} idempotencyKey={}",
                    userId, type, idempotencyKey);
            return id;
        }
    }
}
