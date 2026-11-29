package com.processVisualisation.virtualKitchen.billing;

import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayClient;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayPayment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * The safety net for purchases the browser callback and the webhook both missed (the tab closed mid-payment, the
 * webhook endpoint was down past Razorpay's retries):
 * <ul>
 *   <li>a paid purchase whose credits never landed (a crash between PAID and the grant) is granted;</li>
 *   <li>an unpaid order old enough that the normal paths should have finished is checked with Razorpay, and
 *       fulfilled if it has a captured payment;</li>
 *   <li>an order still unpaid past {@code billing.order-expiry-ms} is marked EXPIRED (a late payment on it is
 *       still honoured by the webhook).</li>
 * </ul>
 * Every action is idempotent, so running on several instances at once is safe.
 */
@Component
public class CreditPurchaseReconciler {

    private static final Logger log = LoggerFactory.getLogger(CreditPurchaseReconciler.class);
    private static final int BATCH = 50;

    private final MongoTemplate mongoTemplate;
    private final CreditPurchaseService purchases;
    private final RazorpayClient razorpay;
    private final BillingProperties properties;
    private final Clock clock;

    @Autowired
    public CreditPurchaseReconciler(MongoTemplate mongoTemplate, CreditPurchaseService purchases,
                                    RazorpayClient razorpay, BillingProperties properties) {
        this(mongoTemplate, purchases, razorpay, properties, Clock.systemUTC());
    }

    CreditPurchaseReconciler(MongoTemplate mongoTemplate, CreditPurchaseService purchases, RazorpayClient razorpay,
                             BillingProperties properties, Clock clock) {
        this.mongoTemplate = mongoTemplate;
        this.purchases = purchases;
        this.razorpay = razorpay;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${billing.reconcile-interval-ms:300000}",
            initialDelayString = "${billing.reconcile-interval-ms:300000}")
    public void reconcile() {
        if (!properties.getRazorpay().isConfigured()) {
            return;
        }
        Instant now = clock.instant();
        int granted = grantPaid();
        int recovered = recoverUnpaid(now);
        int expired = expireAbandoned(now);
        if (granted + recovered + expired > 0) {
            log.warn("event=billing_reconciled granted={} recovered={} expired={}", granted, recovered, expired);
        }
    }

    /** PAID (or reversed) purchases whose credits never landed. */
    int grantPaid() {
        Query query = Query.query(where("paidAt").ne(null).and("creditedAt").is(null)).limit(BATCH);
        int count = 0;
        for (CreditPurchase purchase : mongoTemplate.find(query, CreditPurchase.class)) {
            try {
                purchases.ensureGranted(purchase);
                count++;
            } catch (RuntimeException e) {
                log.error("event=billing_reconcile_grant_failed purchaseId={} errorType={}", purchase.getId(),
                        e.getClass().getSimpleName());
            }
        }
        return count;
    }

    /** Unpaid orders past the grace period: ask Razorpay whether any payment on them was captured. */
    int recoverUnpaid(Instant now) {
        Instant youngest = now.minusMillis(properties.getReconcileMinAgeMs());
        Instant oldest = now.minusMillis(properties.getOrderExpiryMs() * 2);
        Query query = Query.query(where("status").in(CreditPurchaseStatus.CREATED, CreditPurchaseStatus.EXPIRED)
                .and("razorpayOrderId").ne(null)
                .and("createdAt").lt(youngest).gt(oldest)
                .and("paidAt").is(null)).limit(BATCH);
        int count = 0;
        for (CreditPurchase purchase : mongoTemplate.find(query, CreditPurchase.class)) {
            try {
                List<RazorpayPayment> payments = razorpay.fetchOrderPayments(purchase.getRazorpayOrderId());
                Optional<RazorpayPayment> captured = payments.stream().filter(RazorpayPayment::isCaptured).findFirst();
                if (captured.isPresent()) {
                    purchases.fulfil(purchase, captured.get());
                    log.warn("event=billing_reconcile_recovered purchaseId={} paymentId={}", purchase.getId(),
                            captured.get().id());
                    count++;
                }
            } catch (RuntimeException e) {
                log.error("event=billing_reconcile_check_failed purchaseId={} errorType={}", purchase.getId(),
                        e.getClass().getSimpleName());
            }
        }
        return count;
    }

    /** Unpaid orders past expiry stop counting as open. */
    int expireAbandoned(Instant now) {
        Instant cutoff = now.minusMillis(properties.getOrderExpiryMs());
        return (int) mongoTemplate.updateMulti(
                Query.query(where("status").is(CreditPurchaseStatus.CREATED).and("createdAt").lt(cutoff)),
                new Update().set("status", CreditPurchaseStatus.EXPIRED).set("updatedAt", now),
                CreditPurchase.class).getModifiedCount();
    }
}
