package com.processVisualisation.virtualKitchen.billing;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditTransactionType;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayClient;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayPayment;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Purchase rules against an in-memory purchase document and a fake credit balance; Razorpay is mocked. */
class CreditPurchaseServiceTest {

    private static final long USER = -42L;
    private static final String SECRET = "sentinel-key-secret";
    private static final String ORDER = "order_T1";

    private CreditPurchaseRepository repository;
    private MongoTemplate mongo;
    private RazorpayClient razorpay;
    private CreditService credits;
    private BillingProperties properties;
    private CreditPurchaseService service;

    private CreditPurchase stored;
    private final Set<String> appliedRefs = new HashSet<>();
    private final AtomicInteger balance = new AtomicInteger();

    @BeforeEach
    void setUp() {
        repository = mock(CreditPurchaseRepository.class);
        mongo = mock(MongoTemplate.class);
        razorpay = mock(RazorpayClient.class);
        credits = mock(CreditService.class);
        properties = new BillingProperties();
        properties.getRazorpay().setKeyId("rzp_test_x");
        properties.getRazorpay().setKeySecret(SECRET);
        BillingProperties.Pack pack = new BillingProperties.Pack();
        pack.setId("standard");
        pack.setLabel("Standard");
        pack.setCredits(500);
        pack.setPricePaise(44900);
        properties.getPacks().add(pack);
        CreditPackCatalog catalog = new CreditPackCatalog(properties);
        service = new CreditPurchaseService(repository, mongo, catalog, razorpay, credits, properties,
                Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC));

        when(credits.applyExternalCredit(anyLong(), anyString(), anyInt(), any(), anyString())).thenAnswer(inv -> {
            String ref = inv.getArgument(1);
            if (!appliedRefs.add(ref)) {
                return false;
            }
            balance.addAndGet(inv.getArgument(2));
            return true;
        });
        when(repository.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(stored).map(this::copy));
        when(repository.insert(any(CreditPurchase.class))).thenAnswer(inv -> {
            stored = copy(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(CreditPurchase.class))).thenAnswer(inv -> modify(inv.getArgument(0), inv.getArgument(1)));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CreditPurchase.class))).thenAnswer(inv -> {
            CreditPurchase result = modify(inv.getArgument(0), inv.getArgument(1));
            return UpdateResult.acknowledged(result == null ? 0 : 1, (long) (result == null ? 0 : 1), null);
        });
    }

    // ---- creating orders --------------------------------------------------------------------------------------

    @Test
    void anOrderIsPricedByTheServer() {
        when(razorpay.createOrder(eq(44900L), eq("INR"), anyString(), anyMap())).thenReturn(ORDER);

        CreditPurchase purchase = service.createOrder(USER, "standard");

        assertThat(purchase.getAmountPaise()).isEqualTo(44900);
        assertThat(purchase.getCredits()).isEqualTo(500);
        assertThat(purchase.getRazorpayOrderId()).isEqualTo(ORDER);
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.CREATED);
        assertThat(stored.getRazorpayOrderId()).isEqualTo(ORDER);
    }

    @Test
    void anUnknownOrDisabledPackIsRefused() {
        assertThatThrownBy(() -> service.createOrder(USER, "free-credits")).isInstanceOf(BillingException.class);
        verify(razorpay, never()).createOrder(anyLong(), anyString(), anyString(), anyMap());
    }

    @Test
    void tooManyOpenOrdersAreRefused() {
        when(repository.countByUserIdAndStatusAndCreatedAtAfter(eq(USER), eq(CreditPurchaseStatus.CREATED), any()))
                .thenReturn(5L);
        assertThatThrownBy(() -> service.createOrder(USER, "standard")).isInstanceOf(BillingException.class);
    }

    @Test
    void noKeysMeansNoOrders() {
        properties.getRazorpay().setKeySecret("");
        assertThatThrownBy(() -> service.createOrder(USER, "standard")).isInstanceOf(BillingException.class);
        assertThat(service.packs()).isEmpty();
    }

    @Test
    void aFailedGatewayCallClosesThePurchase() {
        when(razorpay.createOrder(anyLong(), anyString(), anyString(), anyMap()))
                .thenThrow(BillingException.gatewayUnavailable(new RuntimeException("down")));
        assertThatThrownBy(() -> service.createOrder(USER, "standard")).isInstanceOf(BillingException.class);
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.EXPIRED);
    }

    // ---- verifying and fulfilling -----------------------------------------------------------------------------

    @Test
    void aVerifiedCapturedPaymentCreditsThePack() {
        openPurchase();
        when(razorpay.fetchPayment("pay_1")).thenReturn(captured("pay_1", 44900));

        CreditPurchase result = service.verifyCheckout(USER, "p1", ORDER, "pay_1", sign(ORDER, "pay_1"));

        assertThat(result.getStatus()).isEqualTo(CreditPurchaseStatus.CREDITED);
        assertThat(result.getRazorpayPaymentId()).isEqualTo("pay_1");
        assertThat(balance.get()).isEqualTo(500);
        verify(credits).applyExternalCredit(USER, "purchase:p1", 500, CreditTransactionType.PURCHASE, "p1");
    }

    @Test
    void callbackWebhookAndReconcilerTogetherCreditOnce() {
        openPurchase();
        RazorpayPayment payment = captured("pay_1", 44900);
        when(razorpay.fetchPayment("pay_1")).thenReturn(payment);

        service.verifyCheckout(USER, "p1", ORDER, "pay_1", sign(ORDER, "pay_1"));
        service.verifyCheckout(USER, "p1", ORDER, "pay_1", sign(ORDER, "pay_1"));
        service.fulfil(copy(stored), payment);
        service.ensureGranted(copy(stored));

        assertThat(balance.get()).isEqualTo(500);
    }

    @Test
    void aBadSignatureIsRejectedBeforeAskingRazorpay() {
        openPurchase();
        assertThatThrownBy(() -> service.verifyCheckout(USER, "p1", ORDER, "pay_1", sign(ORDER, "pay_2")))
                .isInstanceOf(BillingException.class);
        verify(razorpay, never()).fetchPayment(anyString());
        assertThat(balance.get()).isZero();
    }

    @Test
    void someoneElsesPurchaseLooksMissing() {
        openPurchase();
        assertThatThrownBy(() -> service.verifyCheckout(-7L, "p1", ORDER, "pay_1", sign(ORDER, "pay_1")))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void anotherOrdersSignatureIsRejected() {
        openPurchase();
        assertThatThrownBy(() -> service.verifyCheckout(USER, "p1", "order_OTHER", "pay_1",
                sign("order_OTHER", "pay_1"))).isInstanceOf(BillingException.class);
    }

    @Test
    void aWrongAmountIsNeverCredited() {
        openPurchase();
        when(razorpay.fetchPayment("pay_1")).thenReturn(captured("pay_1", 100));

        assertThatThrownBy(() -> service.verifyCheckout(USER, "p1", ORDER, "pay_1", sign(ORDER, "pay_1")))
                .isInstanceOf(BillingException.class);
        assertThat(balance.get()).isZero();
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.CREATED);
    }

    @Test
    void anUncapturedPaymentIsNotCreditedYet() {
        openPurchase();
        when(razorpay.fetchPayment("pay_1"))
                .thenReturn(new RazorpayPayment("pay_1", ORDER, "authorized", 44900, "INR"));

        assertThatThrownBy(() -> service.verifyCheckout(USER, "p1", ORDER, "pay_1", sign(ORDER, "pay_1")))
                .isInstanceOf(BillingException.class);
        assertThat(balance.get()).isZero();
    }

    @Test
    void aLatePaymentOnAnExpiredOrderIsStillHonoured() {
        openPurchase();
        stored.setStatus(CreditPurchaseStatus.EXPIRED);

        CreditPurchase result = service.fulfil(copy(stored), captured("pay_1", 44900));

        assertThat(result.getStatus()).isEqualTo(CreditPurchaseStatus.CREDITED);
        assertThat(balance.get()).isEqualTo(500);
    }

    // ---- refunds and disputes ---------------------------------------------------------------------------------

    @Test
    void aPartialRefundTakesBackItsShareRoundedUpOnce() {
        creditedPurchase();

        service.reverse(copy(stored), "refund:rf_1", 100, false);
        service.reverse(copy(stored), "refund:rf_1", 100, false);

        // ceil(500 x 100 / 44900) = 2
        assertThat(balance.get()).isEqualTo(498);
        assertThat(stored.getReversedCredits()).isEqualTo(2);
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.PARTIALLY_REFUNDED);
    }

    @Test
    void aFullRefundTakesEverythingBack() {
        creditedPurchase();

        service.reverse(copy(stored), "refund:rf_1", 44900, false);

        assertThat(balance.get()).isZero();
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.REFUNDED);
    }

    @Test
    void aRefundOfAnUnpaidPurchaseOnlyMarksIt() {
        openPurchase();

        service.reverse(copy(stored), "refund:rf_1", 44900, false);

        assertThat(balance.get()).isZero();
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.REFUNDED);
        verify(credits, never()).applyExternalCredit(anyLong(), anyString(), anyInt(), any(), anyString());
    }

    @Test
    void aRefundArrivingBeforeTheGrantNetsOut() {
        openPurchase();
        stored.setStatus(CreditPurchaseStatus.PAID);
        stored.setRazorpayPaymentId("pay_1");
        stored.setPaidAt(Instant.parse("2026-11-29T09:00:00Z"));

        service.reverse(copy(stored), "refund:rf_1", 44900, false);

        assertThat(balance.get()).isZero();
        assertThat(appliedRefs).containsExactlyInAnyOrder("purchase:p1", "refund:rf_1");
    }

    @Test
    void aWonDisputeGivesTheCreditsBack() {
        creditedPurchase();

        service.reverse(copy(stored), "dispute:dp_1", 44900, true);
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.DISPUTED);
        assertThat(balance.get()).isZero();

        service.reinstateDispute(copy(stored), "dp_1", 44900);
        service.reinstateDispute(copy(stored), "dp_1", 44900);

        assertThat(balance.get()).isEqualTo(500);
        assertThat(stored.getStatus()).isEqualTo(CreditPurchaseStatus.CREDITED);
    }

    @Test
    void proportionalCreditsRoundUpAndCapAtThePack() {
        CreditPurchase p = new CreditPurchase();
        p.setCredits(500);
        p.setAmountPaise(44900);
        assertThat(CreditPurchaseService.proportionalCredits(p, 100)).isEqualTo(2);
        assertThat(CreditPurchaseService.proportionalCredits(p, 44900)).isEqualTo(500);
        assertThat(CreditPurchaseService.proportionalCredits(p, 99999)).isEqualTo(500);
        assertThat(CreditPurchaseService.proportionalCredits(p, 0)).isZero();
    }

    // ---- helpers ----------------------------------------------------------------------------------------------

    private void openPurchase() {
        stored = new CreditPurchase();
        stored.setId("p1");
        stored.setUserId(USER);
        stored.setPackId("standard");
        stored.setPackLabel("Standard");
        stored.setCredits(500);
        stored.setAmountPaise(44900);
        stored.setCurrency("INR");
        stored.setRazorpayOrderId(ORDER);
        stored.setStatus(CreditPurchaseStatus.CREATED);
        stored.setCreatedAt(Instant.parse("2026-11-29T09:00:00Z"));
    }

    private void creditedPurchase() {
        openPurchase();
        service.fulfil(copy(stored), captured("pay_1", 44900));
        assertThat(balance.get()).isEqualTo(500);
    }

    private static RazorpayPayment captured(String id, long amount) {
        return new RazorpayPayment(id, ORDER, "captured", amount, "INR");
    }

    private static String sign(String orderId, String paymentId) {
        return hmac(orderId + "|" + paymentId);
    }

    private static String hmac(String payload) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(SECRET.getBytes(), "HmacSHA256"));
            return java.util.HexFormat.of().formatHex(mac.doFinal(payload.getBytes()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Applies a conditional update to the stored purchase: {@code status} (value or {@code $in}), and null checks. */
    private CreditPurchase modify(Query query, Update update) {
        if (stored == null) {
            return null;
        }
        Document q = query.getQueryObject();
        Object status = q.get("status");
        if (status instanceof Document in && in.get("$in") instanceof List<?> allowed
                && !allowed.contains(stored.getStatus())) {
            return null;
        }
        if (status instanceof CreditPurchaseStatus s && stored.getStatus() != s) {
            return null;
        }
        if (q.containsKey("creditedAt") && q.get("creditedAt") == null && stored.getCreditedAt() != null) {
            return null;
        }
        if (q.containsKey("paidAt") && q.get("paidAt") == null && stored.getPaidAt() != null) {
            return null;
        }
        Document u = update.getUpdateObject();
        Document set = (Document) u.get("$set");
        if (set != null) {
            for (Map.Entry<String, Object> e : set.entrySet()) {
                switch (e.getKey()) {
                    case "status" -> stored.setStatus((CreditPurchaseStatus) e.getValue());
                    case "razorpayPaymentId" -> stored.setRazorpayPaymentId((String) e.getValue());
                    case "razorpayOrderId" -> stored.setRazorpayOrderId((String) e.getValue());
                    case "paidAt" -> stored.setPaidAt((Instant) e.getValue());
                    case "creditedAt" -> stored.setCreditedAt((Instant) e.getValue());
                    default -> { }
                }
            }
        }
        Document inc = (Document) u.get("$inc");
        if (inc != null) {
            if (inc.get("refundedPaise") != null) {
                stored.setRefundedPaise(stored.getRefundedPaise() + ((Number) inc.get("refundedPaise")).longValue());
            }
            if (inc.get("reversedCredits") != null) {
                stored.setReversedCredits(stored.getReversedCredits() + ((Number) inc.get("reversedCredits")).intValue());
            }
        }
        return copy(stored);
    }

    private CreditPurchase copy(CreditPurchase p) {
        CreditPurchase c = new CreditPurchase();
        c.setId(p.getId());
        c.setUserId(p.getUserId());
        c.setPackId(p.getPackId());
        c.setPackLabel(p.getPackLabel());
        c.setCredits(p.getCredits());
        c.setAmountPaise(p.getAmountPaise());
        c.setCurrency(p.getCurrency());
        c.setRazorpayOrderId(p.getRazorpayOrderId());
        c.setRazorpayPaymentId(p.getRazorpayPaymentId());
        c.setStatus(p.getStatus());
        c.setRefundedPaise(p.getRefundedPaise());
        c.setReversedCredits(p.getReversedCredits());
        c.setCreatedAt(p.getCreatedAt());
        c.setPaidAt(p.getPaidAt());
        c.setCreditedAt(p.getCreditedAt());
        return c;
    }
}
