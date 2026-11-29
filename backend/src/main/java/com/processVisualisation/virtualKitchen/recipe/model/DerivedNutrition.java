package com.processVisualisation.virtualKitchen.recipe.model;

import lombok.Data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Recipe nutrition calculated from the ingredient lines of the recipe's process steps (see
 * {@code RecipeNutritionCalculator}), as opposed to the author-entered {@link NutritionInfo}.
 * <p>
 * Totals are for the whole recipe as cooked: raw ingredient weights times each ingredient's per-100 g
 * values, reduced where a cooking step discards part of an ingredient (deep-frying oil, salt in
 * drained boiling water, a drained marinade). Lines that can't be weighed or have no nutrition yet are
 * left out and listed in {@link #skipped}, and {@link #coverage} says how much of the recipe counted.
 */
@Data
public class DerivedNutrition {

    /** Whole-recipe totals. */
    private Values total = new Values();
    /** {@link #total} divided by {@link #servings}; null when the recipe has no servings. */
    private Values perServing;
    private Integer servings;

    /** Ingredient lines with a catalog ingredient and a quantity (what could be counted at all). */
    private int totalLines;
    /** Lines actually included in the totals. */
    private int countedLines;
    /** countedLines / totalLines, 0..1; 1 when the recipe has no lines. */
    private double coverage = 1d;

    /** False while some catalog ingredient's nutrition is still being estimated. */
    private boolean complete = true;

    private List<Skipped> skipped = new ArrayList<>();
    /** Names of counted ingredients whose amount or values are rough (default unit weights, low AI confidence). */
    private List<String> lowConfidence = new ArrayList<>();

    private Instant computedAt;

    @Data
    public static class Values {
        private double calories;
        private double proteinGrams;
        private double carbohydratesGrams;
        private double fatGrams;
        private double fiberGrams;
        private double sodiumMilligrams;
    }

    public enum SkipReason { CUSTOM_INGREDIENT, UNKNOWN_INGREDIENT, NO_QUANTITY, UNCONVERTIBLE_UNIT, NUTRITION_PENDING, NUTRITION_UNAVAILABLE }

    @Data
    public static class Skipped {
        private String name;
        private SkipReason reason;
    }
}
