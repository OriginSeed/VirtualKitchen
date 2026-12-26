package com.processVisualisation.virtualKitchen.recipe.nutrition;

import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition;
import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;

/**
 * The nutrition a reader sees: each field the author entered, else the derived per-serving value
 * (or the whole-recipe total when the recipe has no servings).
 */
public final class EffectiveNutrition {

    private EffectiveNutrition() {
    }

    /** Whether the values of {@link #of} are for the whole recipe: nobody has said how many it serves. */
    public static boolean isWholeRecipe(RecipeTemplate recipe) {
        DerivedNutrition derived = recipe.getDerivedNutrition();
        return derived != null && derived.getCountedLines() > 0 && derived.getPerServing() == null;
    }

    /** Null when the recipe has neither manual nor derived nutrition. */
    public static NutritionInfo of(RecipeTemplate recipe) {
        NutritionInfo manual = recipe.getNutrition();
        DerivedNutrition derived = recipe.getDerivedNutrition();
        DerivedNutrition.Values values = derived == null || derived.getCountedLines() == 0 ? null
                : derived.getPerServing() != null ? derived.getPerServing() : derived.getTotal();
        if (values == null) return manual;

        NutritionInfo result = new NutritionInfo();
        NutritionInfo m = manual == null ? new NutritionInfo() : manual;
        result.setCalories(m.getCalories() != null ? m.getCalories() : values.getCalories());
        result.setProteinGrams(m.getProteinGrams() != null ? m.getProteinGrams() : values.getProteinGrams());
        result.setCarbohydratesGrams(m.getCarbohydratesGrams() != null ? m.getCarbohydratesGrams() : values.getCarbohydratesGrams());
        result.setFatGrams(m.getFatGrams() != null ? m.getFatGrams() : values.getFatGrams());
        result.setFiberGrams(m.getFiberGrams() != null ? m.getFiberGrams() : values.getFiberGrams());
        result.setSodiumMilligrams(m.getSodiumMilligrams() != null ? m.getSodiumMilligrams() : values.getSodiumMilligrams());
        result.setServings(m.getServings());
        return result;
    }
}
