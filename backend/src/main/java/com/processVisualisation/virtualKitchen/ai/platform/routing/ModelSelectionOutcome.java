package com.processVisualisation.virtualKitchen.ai.platform.routing;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditReservation;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;

import java.util.List;
import java.util.Optional;

/**
 * The result of {@link ModelSelectionService#select}: which model to actually
 * invoke, whether that required falling back from the caller's preferred/default
 * model, and the credit reservation (if any) held against it.
 *
 * @param reservation    the held credit reservation, or {@code null} when nothing is reserved (an
 *                       {@code OPEN_SOURCE} model, or a request already paid for by a credit bundle)
 * @param requestedLevel the quality level the user's request asked for, or null for a direct model choice
 * @param servedLevel    the level actually charged (lower than requested when credits ran short), or null
 * @param failover       the same level's next models, tried in order at the same price if this one's provider fails
 */
public record ModelSelectionOutcome(
        ModelDefinition model,
        boolean usedFallback,
        FallbackReason fallbackReason,
        CreditReservation reservation,
        QualityLevel requestedLevel,
        QualityLevel servedLevel,
        List<ModelDefinition> failover
) {

    public ModelSelectionOutcome {
        failover = failover == null ? List.of() : List.copyOf(failover);
    }

    public ModelSelectionOutcome(ModelDefinition model, boolean usedFallback, FallbackReason fallbackReason,
                                 CreditReservation reservation) {
        this(model, usedFallback, fallbackReason, reservation, null, null, List.of());
    }

    /** The same request moved to the level's next model after a provider failure, keeping the reservation. */
    public Optional<ModelSelectionOutcome> nextFailover() {
        if (failover.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ModelSelectionOutcome(failover.get(0), true, FallbackReason.PROVIDER_FAILURE,
                reservation, requestedLevel, servedLevel, failover.subList(1, failover.size())));
    }
}
