package com.processVisualisation.virtualKitchen.ai.assistant;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * What the user picked in the recipe creator's options panel; sent with every creator message. All optional.
 *
 * @param mealType        e.g. "Dinner"
 * @param mood            mood or occasion, e.g. "Rainy day"
 * @param style           cuisine or style, e.g. "Hyderabadi"
 * @param maxMinutes      total time limit
 * @param skill           Beginner, Intermediate or Advanced
 * @param diet            diet and health options, e.g. "Vegetarian", "Low sodium"
 * @param haveIngredients ingredients the user has at hand
 */
public record CreatorPreferences(
        @Size(max = 60) String mealType,
        @Size(max = 60) String mood,
        @Size(max = 60) String style,
        @Min(1) @Max(1440) Integer maxMinutes,
        @Min(1) @Max(100) Integer servings,
        @Size(max = 60) String skill,
        @Size(max = 20) List<@Size(max = 60) String> diet,
        @Size(max = 30) List<@Size(max = 60) String> haveIngredients) {

    /** Short labels such as "Meal: Dinner", for the saved user message and the prompt; empty when nothing is set. */
    public List<String> labels() {
        List<String> out = new ArrayList<>();
        add(out, "Meal", mealType);
        add(out, "Mood", mood);
        add(out, "Style", style);
        if (maxMinutes != null) out.add("Time: up to " + maxMinutes + " min");
        if (servings != null) out.add("Servings: " + servings);
        add(out, "Skill", skill);
        add(out, "Diet", join(diet));
        add(out, "Have", join(haveIngredients));
        return out;
    }

    private static void add(List<String> out, String label, String value) {
        if (StringUtils.hasText(value)) out.add(label + ": " + value.trim());
    }

    private static String join(List<String> values) {
        if (values == null) return null;
        return String.join(", ", values.stream().filter(StringUtils::hasText).map(String::trim).distinct().toList());
    }
}
