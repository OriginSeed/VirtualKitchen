package com.processVisualisation.virtualKitchen.billing;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditTransactionType;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayClient;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayPayment;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpaySignatures;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Buying credit packs through Razorpay.
 * <ol>
 *   <li>{@link #createOrder}: the server prices the pack, records a CREATED purchase and opens a Razorpay order for
 *       exactly that amount.</li>
 *   <li>The browser pays in Razorpay Checkout and sends back {@code (order_id, payment_id, signature)};
 *       {@link #verifyCheckout} checks the signature and that the purchase is the caller's, then fulfils.</li>
 *   <li>Razorpay's signed {@code payment.captured} / {@code order.paid} webhook fulfils too, and
 *       {@link CreditPurchaseReconciler} asks Razorpay about any purchase both of those missed.</li>
 * </ol>
 * All three paths meet in {@link #fulfil}, which grants only for a <em>captured</em> payment of this order's exact
 * amount and currency, and grants exactly once: the credit is applied through
 * {@link CreditService#applyExternalCredit} keyed {@code purchase:<id>}, and purchase status changes are conditional
 * updates. Refunds and chargebacks take the credits back the same way, once per refund / dispute id.
 */
@Service
public class CreditPurchaseService {

    private static final Logger log = LoggerFactory.getLogger(CreditPurchaseService.class);

    static final String CURRENCY = "INR";
    private static final List<CreditPurchaseStatus> PAYABLE =
            List.of(CreditPurchaseStatus.CREATED, CreditPurchaseStatus.EXPIRED, CreditPurchaseStatus.PAID);

    private final CreditPurchaseRepository purchases;
    private final MongoTemplate mongoTemplate;
    private final CreditPackCatalog catalog;
    private final RazorpayClient razorpay;
    private final CreditService creditService;
    private final BillingProperties properties;
    private final Clock clock;

    @Autowired
    public CreditPurchaseService(CreditPurchaseRepository purchases, MongoTemplate mongoTemplate,
                                 CreditPackCatalog catalog, RazorpayClient razorpay, CreditService creditService,
                                 BillingProperties properties) {
        this(purchases, mongoTemplate, catalog, razorpay, creditService, properties, Clock.systemUTC());
    }

    CreditPurchaseService(CreditPurchaseRepository purchases, MongoTemplate mongoTemplate, CreditPackCatalog catalog,
                          RazorpayClient razorpay, CreditService creditService, BillingProperties properties,
                          Clock clock) {
        this.purchases = purchases;
        this.mongoTemplate = mongoTemplate;
        this.catalog = catalog;
        this.razorpay = razorpay;
        this.creditService = creditService;
        this.properties = properties;
        this.clock = clock;
    }

    public boolean enabled() {
        return properties.getRazorpay().isConfigured();
    }

    /** The packs users can buy (empty when billing is off). */
    public List<CreditPack> packs() {
        return enabled() ? catalog.enabled() : List.of();
    }

    public String publicKeyId() {
        return properties.getRazorpay().getKeyId();
    }

    public String merchantName() {
        return properties.getRazorpay().getMerchantName();
    }

    /**
     * Opens a purchase of {@code packId} for {@code userId}. The amount always comes from the server's own pack list.
     *
     * @return the CREATED purchase, carrying its Razorpay order id
     */
    public CreditPurchase createOrder(Long userId, String packId) {
        if (!enabled()) {
            throw BillingException.disabled();
        }
        CreditPack pack = catalog.findEnabled(packId).orElseThrow(BillingException::unknownPack);

        Instant now = clock.instant();
        long open = purchases.countByUserIdAndStatusAndCreatedAtAfter(userId, CreditPurchaseStatus.CREATED,
                now.minusSeconds(3600));
        if (open >= properties.getMaxOpenOrdersPerHour()) {
            log.warn("event=billing_order_rejected reason=too_many_open_orders userId={} open={}", userId, open);
            throw BillingException.tooManyOpenOrders();
        }

        CreditPurchase purchase = new CreditPurchase();
        purchase.setId(new ObjectId().toHexString());
        purchase.setUserId(userId);
        purchase.setPackId(pack.id());
        purchase.setPackLabel(pack.label());
        purchase.setCredits(pack.credits());
        purchase.setAmountPaise(pack.pricePaise());
        purchase.setCurrency(CURRENCY);
        purchase.setStatus(CreditPurchaseStatus.CREATED);
        purchase.setCreatedAt(now);
        purchase.setUpdatedAt(now);
        purchases.insert(purchase);

        Map<String, String> notes = new LinkedHashMap<>();
        notes.put("purchase_id", purchase.getId());
        notes.put("pack_id", pack.id());
        String orderId;
        try {
            orderId = razorpay.createOrder(pack.pricePaise(), CURRENCY, purchase.getId(), notes);
        } catch (RuntimeException e) {
            // No order exists, so nothing can be paid: close it so it doesn't count against the user's limit.
            mongoTemplate.updateFirst(Query.query(where("_id").is(purchase.getId())),
                    new Update().set("status", CreditPurchaseStatus.EXPIRED).set("updatedAt", clock.instant()),
                    CreditPurchase.class);
            throw e;
        }
        mongoTemplate.updateFirst(Query.query(where("_id").is(purchase.getId())),
                new Update().set("razorpayOrderId", orderId).set("updatedAt", clock.instant()), CreditPurchase.class);
        purchase.setRazorpayOrderId(orderId);
        log.info("event=billing_order_created purchaseId={} userId={} packId={} credits={} amountPaise={} orderId={}",
                purchase.getId(), userId, pack.id(), pack.credits(), pack.pricePaise(), orderId);
        return purchase;
    }

    /**
     * The Checkout success callback, relayed by the browser. Only the caller's own purchase can be verified, the
     * order id must be the one this purchase opened, and the signature must be Razorpay's; the payment itself is then
     * fetched from Razorpay before anything is granted.
     */
    public CreditPurchase verifyCheckout(Long userId, String purchaseId, String orderId, String paymentId,
                                         String signature) {
        CreditPurchase purchase = ownPurchase(userId, purchaseId);
        if (purchase.getRazorpayOrderId() == null || !purchase.getRazorpayOrderId().equals(orderId)) {
            log.warn("event=billing_verify_rejected reason=order_mismatch purchaseId={} userId={}", purchaseId, userId);
            throw BillingException.notVerified("order id does not match the purchase");
        }
        if (!RazorpaySignatures.verifyPayment(orderId, paymentId, signature,
                properties.getRazorpay().getKeySecret())) {
            log.warn("event=billing_verify_rejected reason=bad_signature purchaseId={} userId={}", purchaseId, userId);
            throw BillingException.notVerified("checkout signature mismatch");
        }
        if (isGranted(purchase)) {
            return purchase;
        }
        return fulfil(purchase, razorpay.fetchPayment(paymentId));
    }

    /** The caller's purchase; someone else's is reported as missing, the same as one that doesn't exist. */
    public CreditPurchase ownPurchase(Long userId, String purchaseId) {
        return purchases.findById(purchaseId)
                .filter(p -> p.getUserId() != null && p.getUserId().equals(userId))
                .orElseThrow(() -> new NoSuchElementException("Purchase not found"));
    }

    public List<CreditPurchase> history(Long userId, int limit) {
        return purchases.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, Math.max(1, Math.min(limit, 100))));
    }

    public List<CreditPurchase> adminList(CreditPurchaseStatus status, Long userId, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, 200)));
        if (userId != null) {
            return purchases.findByUserIdOrderByCreatedAtDesc(userId, page);
        }
        return status != null ? purchases.findByStatusOrderByCreatedAtDesc(status, page)
                : purchases.findByOrderByCreatedAtDesc(page);
    }

    /**
     * Grants a purchase's credits for {@code payment}, which must come from Razorpay itself (fetched with our keys or
     * carried by a signed webhook). Safe to call any number of times, from any path, concurrently.
     *
     * @return the purchase as it now stands
     * @throws BillingException (not verified) if the payment isn't a captured payment of this order's amount
     */
    public CreditPurchase fulfil(CreditPurchase purchase, RazorpayPayment payment) {
        String problem = paymentProblem(purchase, payment);
        if (problem != null) {
            log.warn("event=billing_payment_rejected purchaseId={} paymentId={} reason={}",
                    purchase.getId(), payment.id(), problem);
            throw BillingException.notVerified(problem);
        }
        if (isGranted(purchase)) {
            return purchase;
        }

        Instant now = clock.instant();
        CreditPurchase paid = mongoTemplate.findAndModify(
                Query.query(where("_id").is(purchase.getId()).and("status").in(PAYABLE)),
                new Update().set("status", CreditPurchaseStatus.PAID).set("razorpayPaymentId", payment.id())
                        .set("paidAt", now).set("updatedAt", now),
                FindAndModifyOptions.options().returnNew(true), CreditPurchase.class);
        if (paid == null) {
            // Refunded, disputed or already credited in the meantime: report it as it stands.
            return reload(purchase.getId());
        }
        return ensureGranted(paid);
    }

    /**
     * Applies a PAID purchase's credits (exactly once, however often called) and marks it CREDITED.
     */
    CreditPurchase ensureGranted(CreditPurchase purchase) {
        boolean applied = creditService.applyExternalCredit(purchase.getUserId(), grantRef(purchase),
                purchase.getCredits(), CreditTransactionType.PURCHASE, purchase.getId());
        Instant now = clock.instant();
        mongoTemplate.updateFirst(Query.query(where("_id").is(purchase.getId()).and("creditedAt").is(null)),
                new Update().set("creditedAt", now).set("updatedAt", now), CreditPurchase.class);
        mongoTemplate.updateFirst(Query.query(where("_id").is(purchase.getId()).and("status")
                        .is(CreditPurchaseStatus.PAID)),
                new Update().set("status", CreditPurchaseStatus.CREDITED).set("updatedAt", now), CreditPurchase.class);
        if (applied) {
            log.info("event=billing_purchase_credited purchaseId={} userId={} credits={} paymentId={}",
                    purchase.getId(), purchase.getUserId(), purchase.getCredits(), purchase.getRazorpayPaymentId());
        }
        return reload(purchase.getId());
    }

    /**
     * Takes back the credits for a refund ({@code refund:<id>}) or a chargeback ({@code dispute:<id>}) of
     * {@code paise}, once per {@code ref}. Credits already spent leave the balance negative. A purchase never paid
     * (no captured payment seen) has no credits to take back and is just marked.
     *
     * @param disputed true for a chargeback: the purchase is marked DISPUTED
     */
    public void reverse(CreditPurchase purchase, String ref, long paise, boolean disputed) {
        if (purchase.getPaidAt() == null) {
            mongoTemplate.updateFirst(Query.query(where("_id").is(purchase.getId()).and("paidAt").is(null)),
                    new Update().set("status", disputed ? CreditPurchaseStatus.DISPUTED : CreditPurchaseStatus.REFUNDED)
                            .set("updatedAt", clock.instant()), CreditPurchase.class);
            log.warn("event=billing_reversal_before_credit purchaseId={} ref={}", purchase.getId(), ref);
            return;
        }
        // A reversal may arrive before the grant finished: complete the grant first, so the two net out.
        CreditPurchase current = ensureGranted(purchase);
        int credits = clawbackCredits(current, paise);
        boolean applied = creditService.applyExternalCredit(current.getUserId(), ref, -credits,
                CreditTransactionType.PURCHASE_REVERSAL, current.getId());
        if (!applied) {
            return;
        }
        CreditPurchase updated = mongoTemplate.findAndModify(Query.query(where("_id").is(current.getId())),
                new Update().inc("refundedPaise", disputed ? 0 : paise).inc("reversedCredits", credits)
                        .set("updatedAt", clock.instant()),
                FindAndModifyOptions.options().returnNew(true), CreditPurchase.class);
        CreditPurchaseStatus status = disputed ? CreditPurchaseStatus.DISPUTED
                : updated != null && updated.getRefundedPaise() >= updated.getAmountPaise()
                ? CreditPurchaseStatus.REFUNDED : CreditPurchaseStatus.PARTIALLY_REFUNDED;
        mongoTemplate.updateFirst(Query.query(where("_id").is(current.getId())),
                new Update().set("status", status), CreditPurchase.class);
        log.warn("event=billing_purchase_reversed purchaseId={} userId={} ref={} paise={} credits={} status={}",
                current.getId(), current.getUserId(), ref, paise, credits, status);
    }

    /** A chargeback decided in our favour: gives back what {@code dispute:<id>} took, once. */
    public void reinstateDispute(CreditPurchase purchase, String disputeId, long paise) {
        if (purchase.getPaidAt() == null) {
            return;
        }
        int credits = Math.min(proportionalCredits(purchase, paise), Math.max(0, purchase.getReversedCredits()));
        boolean applied = creditService.applyExternalCredit(purchase.getUserId(), "dispute-won:" + disputeId,
                credits, CreditTransactionType.DISPUTE_REINSTATE, purchase.getId());
        if (!applied) {
            return;
        }
        CreditPurchaseStatus status = purchase.getRefundedPaise() <= 0 ? CreditPurchaseStatus.CREDITED
                : purchase.getRefundedPaise() >= purchase.getAmountPaise()
                ? CreditPurchaseStatus.REFUNDED : CreditPurchaseStatus.PARTIALLY_REFUNDED;
        mongoTemplate.updateFirst(Query.query(where("_id").is(purchase.getId())),
                new Update().inc("reversedCredits", -credits).set("status", status).set("updatedAt", clock.instant()),
                CreditPurchase.class);
        log.info("event=billing_dispute_reinstated purchaseId={} userId={} disputeId={} credits={}",
                purchase.getId(), purchase.getUserId(), disputeId, credits);
    }

    public Optional<CreditPurchase> findByOrderId(String orderId) {
        return orderId == null ? Optional.empty() : purchases.findByRazorpayOrderId(orderId);
    }

    public Optional<CreditPurchase> findByPaymentId(String paymentId) {
        return paymentId == null ? Optional.empty() : purchases.findByRazorpayPaymentId(paymentId);
    }

    /** Credits for {@code paise} of the purchase, rounded up, never more than what is still un-reversed. */
    static int clawbackCredits(CreditPurchase purchase, long paise) {
        int remaining = Math.max(0, purchase.getCredits() - purchase.getReversedCredits());
        return Math.min(proportionalCredits(purchase, paise), remaining);
    }

    static int proportionalCredits(CreditPurchase purchase, long paise) {
        if (paise <= 0 || purchase.getAmountPaise() <= 0) {
            return 0;
        }
        long numerator = (long) purchase.getCredits() * Math.min(paise, purchase.getAmountPaise());
        return (int) ((numerator + purchase.getAmountPaise() - 1) / purchase.getAmountPaise());
    }

    /** Why {@code payment} can't pay for {@code purchase}, or null if it can. */
    static String paymentProblem(CreditPurchase purchase, RazorpayPayment payment) {
        if (payment == null || payment.id() == null) {
            return "no_payment";
        }
        if (!payment.isCaptured()) {
            return "not_captured:" + payment.status();
        }
        if (purchase.getRazorpayOrderId() == null || !purchase.getRazorpayOrderId().equals(payment.orderId())) {
            return "order_mismatch";
        }
        if (payment.amount() != purchase.getAmountPaise()) {
            return "amount_mismatch";
        }
        if (!CURRENCY.equalsIgnoreCase(payment.currency()) || !CURRENCY.equalsIgnoreCase(purchase.getCurrency())) {
            return "currency_mismatch";
        }
        if (purchase.getRazorpayPaymentId() != null && !purchase.getRazorpayPaymentId().equals(payment.id())) {
            return "different_payment";
        }
        return null;
    }

    private static boolean isGranted(CreditPurchase purchase) {
        return purchase.getCreditedAt() != null;
    }

    static String grantRef(CreditPurchase purchase) {
        return "purchase:" + purchase.getId();
    }

    private CreditPurchase reload(String purchaseId) {
        return purchases.findById(purchaseId).orElseThrow(() -> new NoSuchElementException("Purchase not found"));
    }
}
