package com.processVisualisation.virtualKitchen.ai.platform.routing;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundleScope;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditReservation;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.ResolvedChoice;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityTierRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Decides which model handles an AI request and reserves the credits for it — the only place fallback logic lives.
 * Neither {@code RecipeProcessGenerationService} nor {@code RecipeProcessVisualizationService} ever reference a
 * provider name, tier, or credit cost directly; they call {@link #select} and act on the returned
 * {@link ModelSelectionOutcome}.
 * <p>
 * For a quality level the level's price is reserved, and the request runs on the level's active model with the
 * level's fallbacks queued for provider failures. When credits are short it steps down a level at a time, then to the
 * model's own open-source fallback. Requests inside an open credit bundle ({@link CreditBundleScope}) reserve
 * nothing: the bundle already paid.
 */
@Service
public class ModelSelectionService {

    private final AiModelRegistry registry;
    private final CreditService creditService;
    /** Null when user preferences don't apply (tests): requests then run on the explicit or default model. */
    private final PreferredModelResolver preferences;

    public ModelSelectionService(AiModelRegistry registry, CreditService creditService) {
        this(registry, creditService, null);
    }

    @Autowired
    public ModelSelectionService(AiModelRegistry registry, CreditService creditService,
                                 PreferredModelResolver preferences) {
        this.registry = registry;
        this.creditService = creditService;
        this.preferences = preferences;
    }

    /**
     * @param preferredModelKey a specific model the caller asked for, or {@code null} to use the
     *                          user's choice (a level or an admin's model) or the configured default
     * @throws NoAvailableModelException if the resolved model needs credits the user doesn't have
     *         and no enabled fallback is configured
     */
    public ModelSelectionOutcome select(Long userId, AiCapability capability, String preferredModelKey) {
        ResolvedChoice choice = resolveCandidate(userId, capability, preferredModelKey);

        if (CreditBundleScope.current(capability).isPresent()) {
            // Already paid for by the bundle the caller opened.
            return new ModelSelectionOutcome(choice.model(), false, FallbackReason.NONE, null,
                    choice.level(), choice.level(), choice.failover());
        }
        if (choice.level() != null) {
            return selectAtLevel(userId, capability, choice);
        }

        ModelDefinition candidate = choice.model();
        if (candidate.getTier() == ModelTier.OPEN_SOURCE) {
            return new ModelSelectionOutcome(candidate, false, FallbackReason.NONE, null);
        }

        Optional<CreditReservation> reservation =
                creditService.reserve(userId, candidate.getCreditCost(), capability, candidate.getKey());

        if (reservation.isPresent()) {
            return new ModelSelectionOutcome(candidate, false, FallbackReason.NONE, reservation.get());
        }

        Optional<ModelDefinition> fallback = freeFallbackFor(candidate);
        if (fallback.isPresent()) {
            return new ModelSelectionOutcome(fallback.get(), true, FallbackReason.INSUFFICIENT_CREDITS, null);
        }

        throw new NoAvailableModelException(capability);
    }

    /** Reserves the level's price; when short, the next lower level's; then the model's own (free) fallback. */
    private ModelSelectionOutcome selectAtLevel(Long userId, AiCapability capability, ResolvedChoice choice) {
        QualityTierRegistry tiers = preferences.tiers();
        QualityLevel requested = choice.level();
        for (QualityLevel level = requested; level != null; level = level.lower().orElse(null)) {
            List<ModelDefinition> chain = level == requested ? choice.chain() : tiers.chainFor(capability, level);
            if (chain.isEmpty()) {
                continue;
            }
            int cost = level == requested ? choice.creditCost() : tiers.costFor(capability, level);
            ModelDefinition model = chain.get(0);
            Optional<CreditReservation> reservation =
                    creditService.reserve(userId, cost, capability, model.getKey(), model.getTier(), level);
            if (reservation.isPresent()) {
                boolean steppedDown = level != requested;
                return new ModelSelectionOutcome(model, steppedDown,
                        steppedDown ? FallbackReason.INSUFFICIENT_CREDITS : FallbackReason.NONE,
                        reservation.get(), requested, level, chain.subList(1, chain.size()));
            }
        }
        Optional<ModelDefinition> fallback = freeFallbackFor(choice.model());
        if (fallback.isPresent()) {
            return new ModelSelectionOutcome(fallback.get(), true, FallbackReason.INSUFFICIENT_CREDITS, null,
                    requested, null, List.of());
        }
        throw new NoAvailableModelException(capability);
    }

    /**
     * The model's out-of-credits fallback, only if it is free: the fallback runs with no reservation, so a paid one
     * would serve the request without charging for it.
     */
    private Optional<ModelDefinition> freeFallbackFor(ModelDefinition model) {
        return registry.fallbackFor(model)
                .filter(fallback -> fallback.getTier() == ModelTier.OPEN_SOURCE || fallback.getCreditCost() <= 0);
    }

    /** The caller's explicit model, else the user's own choice, else the admin's default for {@code capability}. */
    private ResolvedChoice resolveCandidate(Long userId, AiCapability capability, String preferredModelKey) {
        if (preferredModelKey != null) {
            Optional<ModelDefinition> preferred = registry.find(preferredModelKey).filter(ModelDefinition::isEnabled);
            if (preferred.isPresent()) {
                return ResolvedChoice.direct(preferred.get());
            }
        }
        if (preferences != null) {
            return preferences.resolveChoice(userId, capability);
        }
        return ResolvedChoice.direct(registry.defaultFor(capability));
    }
}
