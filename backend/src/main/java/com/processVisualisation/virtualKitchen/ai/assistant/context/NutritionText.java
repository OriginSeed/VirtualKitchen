package com.processVisualisation.virtualKitchen.ai.assistant.context;

import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Short nutrition text for prompts, such as {@code 420 kcal, protein 28 g, carbs 12 g, fat 30 g}. */
public final class NutritionText {

    private NutritionText() {
    }

    /** Null when there are no values. */
    public static String of(NutritionInfo n) {
        if (n == null) return null;
        List<String> parts = new ArrayList<>();
        add(parts, n.getCalories(), "", " kcal");
        add(parts, n.getProteinGrams(), "protein ", " g");
        add(parts, n.getCarbohydratesGrams(), "carbs ", " g");
        add(parts, n.getFatGrams(), "fat ", " g");
        add(parts, n.getFiberGrams(), "fiber ", " g");
        add(parts, n.getSodiumMilligrams(), "sodium ", " mg");
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static void add(List<String> parts, Double value, String prefix, String unit) {
        if (value == null) return;
        String number = value >= 10 || value == Math.rint(value)
                ? String.valueOf(Math.round(value))
                : String.format(Locale.ROOT, "%.1f", value);
        parts.add(prefix + number + unit);
    }
}
