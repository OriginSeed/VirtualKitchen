package com.processVisualisation.virtualKitchen.recipe.nutrition;

import java.util.Map;
import java.util.Set;

/**
 * How much of an ingredient line actually ends up in the dish, by the step's action and the
 * ingredient's category (ids from {@code stepCatalogs.data.json}).
 * <p>
 * Cooking mostly moves water, so the macronutrients of the raw ingredients survive into the dish and
 * a raw-weight sum is right for most lines (factor 1). The exceptions are steps that throw part of an
 * ingredient away with the cooking medium:
 * <ul>
 *   <li>deep-frying: food absorbs roughly 10–20% of the oil, the rest stays in the pan;</li>
 *   <li>boiling/blanching/poaching/soaking: only a small share of the salt in the water is absorbed;</li>
 *   <li>marinating/brining: most of the liquid, oil and salt is drained off.</li>
 * </ul>
 * Factors are deliberately coarse averages; they are a lookup, not a model.
 */
public final class ConsumptionRules {

    static final String OILS_FATS = "oils-fats";
    static final String SALT_SEASONINGS = "salt-seasonings";
    static final String LIQUIDS = "liquids";

    static final double DEEP_FRY_OIL = 0.15;
    static final double COOKING_WATER_SALT = 0.15;
    static final double DRAINED_MARINADE = 0.3;
    static final double DRAINED_BRINE_SALT = 0.2;

    private static final Set<String> DEEP_FRY = Set.of("deep-fry");
    private static final Set<String> COOKING_WATER = Set.of("boil", "blanch", "parboil", "poach", "soak");

    private static final Map<String, Double> MARINATE = Map.of(
            OILS_FATS, DRAINED_MARINADE, LIQUIDS, DRAINED_MARINADE, SALT_SEASONINGS, DRAINED_MARINADE);
    private static final Map<String, Double> BRINE = Map.of(
            SALT_SEASONINGS, DRAINED_BRINE_SALT, LIQUIDS, DRAINED_BRINE_SALT);

    private ConsumptionRules() {
    }

    /**
     * @param action   the step's action id (e.g. {@code deep-fry}); may be null
     * @param category the ingredient's category id (e.g. {@code oils-fats}); may be null
     * @return the fraction of the line that is eaten, 0..1
     */
    public static double consumedFraction(String action, String category) {
        if (action == null || category == null) return 1d;
        if (DEEP_FRY.contains(action) && OILS_FATS.equals(category)) return DEEP_FRY_OIL;
        if (COOKING_WATER.contains(action) && SALT_SEASONINGS.equals(category)) return COOKING_WATER_SALT;
        if ("marinate".equals(action)) return MARINATE.getOrDefault(category, 1d);
        if ("brine".equals(action)) return BRINE.getOrDefault(category, 1d);
        return 1d;
    }
}
