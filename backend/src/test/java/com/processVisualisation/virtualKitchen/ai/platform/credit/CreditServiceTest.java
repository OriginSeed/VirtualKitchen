package com.processVisualisation.virtualKitchen.ai.platform.credit;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Exactly-once rules of {@link CreditService}, against an in-memory stand-in for the one {@code user_ai_credits}
 * document: it evaluates the guards this service relies on ({@code availableBalance >= x},
 * {@code openReservations == id}, {@code appliedPaymentRefs != ref}) and applies {@code $inc / $addToSet / $pull}.
 */
class CreditServiceTest {

    private static final long USER = -9001L;

    private MongoTemplate mongo;
    private AiCreditTransactionRepository ledger;
    private CreditService credits;
    private UserAiCredit account;
    private final List<AiCreditTransaction> entries = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        ledger = mock(AiCreditTransactionRepository.class);
        AiCreditProperties properties = new AiCreditProperties();
        properties.setSignupGrant(50);
        credits = new CreditService(mongo, properties, ledger);

        when(ledger.save(any())).thenAnswer(inv -> {
            AiCreditTransaction tx = inv.getArgument(0);
            if (tx.getIdempotencyKey() != null
                    && entries.stream().anyMatch(e -> tx.getIdempotencyKey().equals(e.getIdempotencyKey()))) {
                throw new DuplicateKeyException("dup");
            }
            entries.add(tx);
            return tx;
        });
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(UserAiCredit.class))).thenAnswer(inv -> apply(inv.getArgument(0), inv.getArgument(1),
                inv.getArgument(2)));
        when(mongo.findOne(any(Query.class), eq(UserAiCredit.class))).thenAnswer(inv -> account);
    }

    @Test
    void newAccountGetsTheWelcomeGrantOnce() {
        UserAiCredit first = credits.getOrCreateAccount(USER);
        credits.getOrCreateAccount(USER);

        assertThat(first.getAvailableBalance()).isEqualTo(50);
        assertThat(entries).filteredOn(e -> e.getType() == CreditTransactionType.SIGNUP_GRANT).hasSize(1);
        assertThat(entries.get(0).getIdempotencyKey()).isEqualTo("signup:" + USER);
    }

    @Test
    void aReservationIsRefundedOnlyOnceWhenWorkerAndReconcilerRace() {
        CreditReservation reservation = credits.reserve(USER, 4, AiCapability.TEXT_TO_TEXT, "m").orElseThrow();
        assertThat(account.getAvailableBalance()).isEqualTo(46);
        assertThat(account.getOpenReservations()).containsExactly(reservation.transactionId());

        credits.release(USER, reservation, "job", null);   // the reconciler
        credits.release(USER, reservation, "job", null);   // the late worker
        credits.consume(USER, reservation, "job", null);   // or a worker that succeeded after all

        assertThat(account.getAvailableBalance()).isEqualTo(50);
        assertThat(account.getReservedBalance()).isZero();
        assertThat(account.getOpenReservations()).isEmpty();
        assertThat(entries).filteredOn(e -> e.getType() == CreditTransactionType.RELEASE).hasSize(1);
        assertThat(entries).filteredOn(e -> e.getType() == CreditTransactionType.CONSUME).isEmpty();
    }

    @Test
    void consumeKeepsTheChargeAndClosesTheReservation() {
        CreditReservation reservation = credits.reserve(USER, 2, AiCapability.TEXT_TO_TEXT, "m").orElseThrow();

        credits.consume(USER, reservation, "job", null);
        credits.release(USER, reservation, "job", null);

        assertThat(account.getAvailableBalance()).isEqualTo(48);
        assertThat(account.getReservedBalance()).isZero();
    }

    @Test
    void reserveIsRefusedWhenTheBalanceIsShort() {
        credits.getOrCreateAccount(USER);
        assertThat(credits.reserve(USER, 51, AiCapability.TEXT_TO_TEXT, "m")).isEmpty();
        assertThat(account.getAvailableBalance()).isEqualTo(50);
    }

    @Test
    void anExternalCreditIsAppliedOncePerRef() {
        assertThat(credits.applyExternalCredit(USER, "purchase:p1", 500, CreditTransactionType.PURCHASE, "p1"))
                .isTrue();
        assertThat(credits.applyExternalCredit(USER, "purchase:p1", 500, CreditTransactionType.PURCHASE, "p1"))
                .isFalse();

        assertThat(account.getAvailableBalance()).isEqualTo(550);
        assertThat(account.getLifetimePurchasedCredits()).isEqualTo(500);
        assertThat(entries).filteredOn(e -> e.getType() == CreditTransactionType.PURCHASE).hasSize(1);
    }

    @Test
    void anAdminsChangeSentTwiceIsMadeOnce() {
        assertThat(credits.adjust(USER, 30, "r1").orElseThrow().getAvailableBalance()).isEqualTo(80);
        assertThat(credits.adjust(USER, 30, "r1").orElseThrow().getAvailableBalance()).isEqualTo(80);
        assertThat(credits.adjust(USER, 30, "r2").orElseThrow().getAvailableBalance()).isEqualTo(110);

        assertThat(credits.adjust(USER, -500, "r3")).isEmpty();
        assertThat(entries).filteredOn(e -> e.getType() == CreditTransactionType.ADMIN_ADJUSTMENT).hasSize(2);
    }

    @Test
    void aClawbackMayTakeTheBalanceBelowZero() {
        credits.applyExternalCredit(USER, "purchase:p1", 100, CreditTransactionType.PURCHASE, "p1");
        CreditReservation spent = credits.reserve(USER, 150, AiCapability.TEXT_TO_TEXT, "m").orElseThrow();
        credits.consume(USER, spent, "job", null);

        credits.applyExternalCredit(USER, "refund:r1", -100, CreditTransactionType.PURCHASE_REVERSAL, "p1");

        assertThat(account.getAvailableBalance()).isEqualTo(-100);
        assertThat(credits.reserve(USER, 1, AiCapability.TEXT_TO_TEXT, "m")).isEmpty();
    }

    @Test
    void aReservationMadeBeforeTrackingIsFinalizedOnceThroughItsLedgerEntry() {
        credits.getOrCreateAccount(USER);
        account.setAvailableBalance(46);
        account.setReservedBalance(4);
        CreditReservation legacy = new CreditReservation("legacy-tx", 4, AiCapability.TEXT_TO_TEXT, "m");
        AiCreditTransaction claimed = new AiCreditTransaction();
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditTransaction.class))).thenReturn(claimed).thenReturn(null);

        credits.release(USER, legacy, "job", null);
        credits.release(USER, legacy, "job", null);

        assertThat(account.getAvailableBalance()).isEqualTo(50);
        assertThat(account.getReservedBalance()).isZero();
        verify(mongo, times(2)).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditTransaction.class));
    }

    @Test
    void zeroCostReservationsNeverTouchTheBalance() {
        Optional<CreditReservation> free = credits.reserve(USER, 0, AiCapability.TEXT_TO_TEXT, "free");
        credits.release(USER, free.orElseThrow(), "job", null);

        assertThat(account).isNull();
        verify(ledger, never()).save(any());
    }

    @Test
    void creditsHeldByNothingThatStillRunsAreGivenBack() {
        CreditReservation lost = credits.reserve(USER, 4, AiCapability.TEXT_TO_TEXT, "m").orElseThrow();
        CreditReservation running = credits.reserve(USER, 6, AiCapability.TEXT_TO_TEXT, "m").orElseThrow();
        when(mongo.find(any(Query.class), eq(UserAiCredit.class))).thenAnswer(inv -> List.of(copy()));
        when(ledger.findById(lost.transactionId())).thenReturn(entries.stream()
                .filter(e -> lost.transactionId().equals(e.getId())).findFirst());

        assertThat(credits.releaseAbandoned(Instant.now().minusSeconds(3600), id -> false)).as("still fresh").isZero();
        assertThat(credits.releaseAbandoned(Instant.now().plusSeconds(3600), running.transactionId()::equals)).isEqualTo(1);

        assertThat(account.getAvailableBalance()).isEqualTo(44);
        assertThat(account.getOpenReservations()).containsExactly(running.transactionId());
    }

    // ---- the in-memory document -------------------------------------------------------------------------------

    private UserAiCredit apply(Query query, Update update, FindAndModifyOptions options) {
        org.bson.Document q = query.getQueryObject();
        org.bson.Document u = update.getUpdateObject();
        boolean upsert = options.isUpsert();
        if (account == null) {
            if (!upsert) {
                return null;
            }
            account = new UserAiCredit();
            account.setUserId(USER);
            org.bson.Document onInsert = (org.bson.Document) u.get("$setOnInsert");
            account.setAvailableBalance((Integer) onInsert.get("availableBalance"));
            account.setSignupGrant((Integer) onInsert.get("signupGrant"));
            return options.isReturnNew() ? copy() : null;
        }
        if (!matches(q)) {
            return null;
        }
        UserAiCredit before = copy();
        org.bson.Document inc = (org.bson.Document) u.get("$inc");
        if (inc != null) {
            account.setAvailableBalance(account.getAvailableBalance() + num(inc, "availableBalance"));
            account.setReservedBalance(account.getReservedBalance() + num(inc, "reservedBalance"));
            account.setLifetimePurchasedCredits(account.getLifetimePurchasedCredits()
                    + num(inc, "lifetimePurchasedCredits"));
        }
        org.bson.Document add = (org.bson.Document) u.get("$addToSet");
        if (add != null) {
            if (add.get("openReservations") != null) {
                account.getOpenReservations().add((String) add.get("openReservations"));
            }
            if (add.get("appliedPaymentRefs") != null) {
                account.getAppliedPaymentRefs().add((String) add.get("appliedPaymentRefs"));
            }
        }
        org.bson.Document pull = (org.bson.Document) u.get("$pull");
        if (pull != null && pull.get("openReservations") != null) {
            account.getOpenReservations().remove(pull.get("openReservations"));
        }
        return options.isReturnNew() ? copy() : before;
    }

    private boolean matches(org.bson.Document q) {
        Object balance = q.get("availableBalance");
        if (balance instanceof org.bson.Document gte && account.getAvailableBalance() < (Integer) gte.get("$gte")) {
            return false;
        }
        Object open = q.get("openReservations");
        if (open instanceof String id && !account.getOpenReservations().contains(id)) {
            return false;
        }
        Object refs = q.get("appliedPaymentRefs");
        return !(refs instanceof org.bson.Document ne && account.getAppliedPaymentRefs().contains(ne.get("$ne")));
    }

    private static int num(org.bson.Document inc, String key) {
        Object value = inc.get(key);
        return value == null ? 0 : ((Number) value).intValue();
    }

    private UserAiCredit copy() {
        UserAiCredit c = new UserAiCredit();
        c.setUserId(account.getUserId());
        c.setAvailableBalance(account.getAvailableBalance());
        c.setReservedBalance(account.getReservedBalance());
        c.setLifetimePurchasedCredits(account.getLifetimePurchasedCredits());
        c.setSignupGrant(account.getSignupGrant());
        c.setOpenReservations(new ArrayList<>(account.getOpenReservations()));
        c.setAppliedPaymentRefs(new ArrayList<>(account.getAppliedPaymentRefs()));
        return c;
    }
}
