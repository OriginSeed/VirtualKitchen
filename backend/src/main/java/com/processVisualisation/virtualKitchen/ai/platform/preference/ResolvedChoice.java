package com.processVisualisation.virtualKitchen.ai.platform.preference;

import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;

import java.util.List;

/**
 * What a user's request runs on before any credit step-down: a quality level (its price and its models in order),
 * or one specific model (an admin's override, or a caller-named model) at that model's own price.
 *
 * @param model      the model tried first
 * @param level      the quality level, or null for a direct model choice
 * @param creditCost credits one request costs
 * @param chain      every model the request may use, in order, starting with {@code model}
 */
public record ResolvedChoice(ModelDefinition model, QualityLevel level, int creditCost, List<ModelDefinition> chain) {

    public ResolvedChoice {
        chain = chain == null || chain.isEmpty() ? List.of(model) : List.copyOf(chain);
    }

    /** A single model at its own price: 0 for open-source models. */
    public static ResolvedChoice direct(ModelDefinition model) {
        int cost = model.getTier() == ModelTier.OPEN_SOURCE ? 0 : Math.max(0, model.getCreditCost());
        return new ResolvedChoice(model, null, cost, List.of(model));
    }

    /** The models after {@link #model}, for failover. */
    public List<ModelDefinition> failover() {
        return chain.subList(1, chain.size());
    }
}
