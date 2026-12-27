package com.processVisualisation.virtualKitchen.ai.platform.credit;

import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.ResolvedChoice;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityTierRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Bills several requests as one batch charge (narration steps: one charge per {@code speechStepsPerCharge} steps).
 * See {@link CreditBundle}. Only applies to a quality level: a request on an admin's specific-model override keeps
 * the per-request price.
 */
@Service
public class CreditBundleService {

    private static final Logger log = LoggerFactory.getLogger(CreditBundleService.class);

    private final MongoTemplate mongoTemplate;
    private final CreditService creditService;
    private final PreferredModelResolver resolver;

    public CreditBundleService(MongoTemplate mongoTemplate, CreditService creditService, PreferredModelResolver resolver) {
        this.mongoTemplate = mongoTemplate;
        this.creditService = creditService;
        this.resolver = resolver;
    }

    /**
     * Reserves the batch price of {@code requests} requests at the user's level for {@code capability}, stepping
     * down a level at a time when credits are short.
     *
     * @return the open bundle, or empty when there is nothing to bundle (no requests, no quality levels, a specific
     *         model override) or the user can't pay even the lowest level; requests are then billed one by one
     */
    public Optional<CreditBundle> open(Long userId, AiCapability capability, int requests) {
        QualityTierRegistry tiers = resolver.tiers();
        if (requests <= 0 || tiers == null || userId == null) {
            return Optional.empty();
        }
        ResolvedChoice choice = resolver.resolveChoice(userId, capability);
        if (choice.level() == null) {
            return Optional.empty();
        }
        int stepsPerCharge = tiers.speechStepsPerCharge();
        for (QualityLevel level = choice.level(); level != null; level = level.lower().orElse(null)) {
            List<ModelDefinition> chain = level == choice.level() ? choice.chain() : tiers.chainFor(capability, level);
            if (chain.isEmpty()) {
                continue;
            }
            int unitCost = level == choice.level() ? choice.creditCost() : tiers.costFor(capability, level);
            int total = CreditBundle.creditsFor(requests, stepsPerCharge, unitCost);
            ModelDefinition model = chain.get(0);
            Optional<CreditReservation> reservation =
                    creditService.reserve(userId, total, capability, model.getKey(), model.getTier(), level);
            if (reservation.isEmpty()) {
                continue;
            }
            return Optional.of(opened(userId, model, level, requests, stepsPerCharge, unitCost, reservation.get()));
        }
        log.info("event=ai_credit_bundle_not_opened userId={} capability={} requests={} reason=insufficient_credits",
                userId, capability, requests);
        return Optional.empty();
    }

    /**
     * {@link #open} at a price the caller names, for {@code requests} requests that only {@code model} may serve.
     *
     * @param credits what all of them cost together; 0 opens a bundle that charges nothing
     * @param stepsPerCharge requests one credit pays for, when only some of them succeed (0 = one credit for any)
     * @return empty when the user can't pay
     */
    public Optional<CreditBundle> openFixed(Long userId, ModelDefinition model, int requests, int credits, int stepsPerCharge) {
        Optional<CreditReservation> reservation =
                creditService.reserve(userId, credits, model.getCapability(), model.getKey(), model.getTier(), null);
        if (reservation.isEmpty()) {
            log.info("event=ai_credit_bundle_not_opened userId={} capability={} requests={} reason=insufficient_credits",
                    userId, model.getCapability(), requests);
            return Optional.empty();
        }
        return Optional.of(opened(userId, model, null, requests, stepsPerCharge, credits == 0 ? 0 : 1, reservation.get()));
    }

    /** Stores the bundle that settles {@code reservation}. */
    private CreditBundle opened(Long userId, ModelDefinition model, QualityLevel level, int requests, int stepsPerCharge,
                                int unitCost, CreditReservation reservation) {
        CreditBundle bundle = new CreditBundle();
        bundle.setId(UUID.randomUUID().toString());
        bundle.setUserId(userId);
        bundle.setCapability(reservation.capability());
        bundle.setQualityLevel(level);
        bundle.setModelKey(model.getKey());
        bundle.setModelTier(model.getTier());
        bundle.setUnitCost(unitCost);
        bundle.setStepsPerCharge(stepsPerCharge);
        bundle.setExpected(requests);
        bundle.setReservationTransactionId(reservation.transactionId());
        bundle.setReservedCredits(reservation.cost());
        bundle.setStatus(CreditBundle.Status.OPEN);
        bundle.setCreatedAt(Instant.now());
        try {
            mongoTemplate.save(bundle);
        } catch (RuntimeException e) {
            // Nothing would ever settle a hold without its bundle: hand the credits back now.
            creditService.release(userId, reservation, "bundle:" + bundle.getId(), null);
            throw e;
        }
        log.info("event=ai_credit_bundle_opened bundleId={} userId={} capability={} level={} requests={} stepsPerCharge={} "
                        + "unitCost={} reserved={}",
                bundle.getId(), userId, bundle.getCapability(), level, requests, stepsPerCharge, unitCost, reservation.cost());
        return bundle;
    }

    /**
     * Records that one of the bundle's requests finished; settles the bundle when it was the last.
     *
     * @param charged whether it called a provider (a reused artifact or a failure is not charged)
     */
    public void record(String bundleId, boolean charged) {
        if (bundleId == null) {
            return;
        }
        CreditBundle updated = mongoTemplate.findAndModify(
                Query.query(where("_id").is(bundleId).and("status").is(CreditBundle.Status.OPEN)),
                new Update().inc("finished", 1).inc("charged", charged ? 1 : 0),
                FindAndModifyOptions.options().returnNew(true),
                CreditBundle.class);
        if (updated != null && updated.getFinished() >= updated.getExpected()) {
            settle(updated);
        }
    }

    /** Whether an open bundle still holds this reservation. */
    public boolean holds(String reservationId) {
        return mongoTemplate.exists(Query.query(where("reservationTransactionId").is(reservationId)
                .and("status").is(CreditBundle.Status.OPEN)), CreditBundle.class);
    }

    /** Settles bundles still open after {@code olderThan} (their requests died with a restart). */
    public int settleStale(Instant olderThan) {
        List<CreditBundle> stale = mongoTemplate.find(
                Query.query(where("status").is(CreditBundle.Status.OPEN).and("createdAt").lt(olderThan)),
                CreditBundle.class);
        int settled = 0;
        for (CreditBundle bundle : stale) {
            if (settle(bundle)) {
                settled++;
            }
        }
        return settled;
    }

    /**
     * Applies the charge, then marks the bundle settled. The charge itself applies once however often it is tried, so
     * a bundle whose settling broke off halfway stays OPEN and is settled by the next sweep.
     */
    private boolean settle(CreditBundle bundle) {
        int consumed = Math.min(bundle.getReservedCredits(),
                CreditBundle.creditsFor(bundle.getCharged(), bundle.getStepsPerCharge(), bundle.getUnitCost()));
        creditService.settle(bundle.getUserId(), bundle.reservation(), consumed, "bundle:" + bundle.getId());
        CreditBundle won = mongoTemplate.findAndModify(
                Query.query(where("_id").is(bundle.getId()).and("status").is(CreditBundle.Status.OPEN)),
                new Update().set("status", CreditBundle.Status.SETTLED).set("settledAt", Instant.now())
                        .set("consumedCredits", consumed),
                FindAndModifyOptions.options().returnNew(true),
                CreditBundle.class);
        if (won == null) {
            return false;
        }
        log.info("event=ai_credit_bundle_settled bundleId={} userId={} capability={} level={} expected={} finished={} "
                        + "charged={} reserved={} consumed={}",
                won.getId(), won.getUserId(), won.getCapability(), won.getQualityLevel(), won.getExpected(),
                won.getFinished(), won.getCharged(), won.getReservedCredits(), consumed);
        return true;
    }
}
