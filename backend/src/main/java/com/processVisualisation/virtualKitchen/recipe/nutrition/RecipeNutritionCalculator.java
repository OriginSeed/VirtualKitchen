package com.processVisualisation.virtualKitchen.recipe.nutrition;

import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition;
import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition.SkipReason;
import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition.Values;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipeorder.service.RecipeRequirementCalculator;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.model.IngredientNutrition;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionException;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService.Basis;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService.ConversionResult;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Derives a recipe's nutrition from the ingredient lines of its process steps.
 * <p>
 * Walks the steps exactly as {@link RecipeRequirementCalculator} does (every process once, each raw
 * ingredient line counted where a step adds it), converts each line to grams, scales the ingredient's
 * per-100 g values by that weight and by {@link ConsumptionRules#consumedFraction} for the step's action,
 * and sums. Plain water counts as zero, whatever its amount. Lines that can't be counted are never guessed at: they are left out and reported.
 */
public final class RecipeNutritionCalculator {

    /** Below this AI confidence a counted ingredient is flagged as a rough estimate. */
    static final double LOW_CONFIDENCE = 0.5;

    /** Catalog names of plain water: nothing to estimate, so it is counted as zero and never sent to AI. */
    private static final Set<String> PLAIN_WATER = Set.of("water", "warm water", "hot water", "boiling water", "cold water",
            "ice water", "drinking water", "ice", "ice cube", "ice cubes");

    private final UnitConversionService conversions;

    public RecipeNutritionCalculator(UnitConversionService conversions) {
        this.conversions = conversions;
    }

    /**
     * @param ingredientsById the catalog ingredients the processes reference
     * @param servings        the recipe's servings, or null to report totals only
     */
    public DerivedNutrition calculate(List<Process> processes, Map<Long, Ingredient> ingredientsById,
                                      Integer servings, Instant now) {
        DerivedNutrition result = new DerivedNutrition();
        Values total = result.getTotal();
        Map<String, DerivedNutrition.Skipped> skipped = new LinkedHashMap<>();
        Set<String> lowConfidence = new LinkedHashSet<>();
        Set<Long> seenProcesses = new HashSet<>();
        int totalLines = 0;
        int counted = 0;

        for (Process process : processes) {
            if (process == null || process.getNodes() == null) continue;
            if (process.getId() != null && !seenProcesses.add(process.getId())) continue;
            for (Process.ProcessNode node : process.getNodes()) {
                if (node == null || node.getKind() != ProcessNodeKind.STEP) continue;
                String action = stepAction(node);
                for (Map<?, ?> line : RecipeRequirementCalculator.ingredientLines(node)) {
                    String ref = asString(line.get("ingredientId"));
                    if (ref == null || ref.isBlank()) continue; // an empty picker row adds nothing
                    totalLines++;

                    Long id = RecipeRequirementCalculator.parseId(ref);
                    if (id == null) {
                        String custom = asString(line.get("customIngredientName"));
                        skip(skipped, custom != null && !custom.isBlank() ? custom.trim() : ref, SkipReason.CUSTOM_INGREDIENT);
                        continue;
                    }
                    Ingredient ingredient = ingredientsById.get(id);
                    if (ingredient == null) {
                        skip(skipped, "Ingredient #" + id, SkipReason.UNKNOWN_INGREDIENT);
                        continue;
                    }
                    if (isPlainWater(ingredient)) {
                        counted++;
                        continue;
                    }
                    IngredientNutrition nutrition = ingredient.getNutrition();
                    if (nutrition == null || !nutrition.isReady()) {
                        boolean pending = nutrition == null || nutrition.getStatus() != IngredientNutrition.Status.FAILED;
                        if (pending) result.setComplete(false);
                        skip(skipped, ingredient.getName(), pending ? SkipReason.NUTRITION_PENDING : SkipReason.NUTRITION_UNAVAILABLE);
                        continue;
                    }

                    Double quantity = RecipeRequirementCalculator.asDouble(line.get("quantity"));
                    String unit = asString(line.get("unit"));
                    if (quantity == null || conversions.isNominalUnit(unit)) {
                        skip(skipped, ingredient.getName(), SkipReason.NO_QUANTITY);
                        continue;
                    }
                    ConversionResult grams;
                    try {
                        grams = conversions.convert(quantity, unit, "g", ingredient);
                    } catch (UnitConversionException e) {
                        skip(skipped, ingredient.getName(), SkipReason.UNCONVERTIBLE_UNIT);
                        continue;
                    }

                    double factor = grams.value() / 100d * ConsumptionRules.consumedFraction(action, ingredient.getCategory());
                    add(total, nutrition, factor);
                    counted++;
                    if (grams.basis() == Basis.DEFAULT_FACTOR
                            || (nutrition.getConfidence() != null && nutrition.getConfidence() < LOW_CONFIDENCE)) {
                        lowConfidence.add(ingredient.getName());
                    }
                }
            }
        }

        if (servings != null && servings > 0) {
            result.setServings(servings);
            result.setPerServing(divide(total, servings));
        }
        round(total);
        result.setTotalLines(totalLines);
        result.setCountedLines(counted);
        result.setCoverage(totalLines == 0 ? 1d : Math.round(counted * 1000d / totalLines) / 1000d);
        result.setSkipped(List.copyOf(skipped.values()));
        result.setLowConfidence(List.copyOf(lowConfidence));
        result.setComputedAt(now);
        return result;
    }

    /** Whether the ingredient is plain water or ice, which has no nutrition to estimate. */
    static boolean isPlainWater(Ingredient ingredient) {
        return ingredient.getName() != null && PLAIN_WATER.contains(ingredient.getName().trim().toLowerCase(Locale.ROOT));
    }

    private static String stepAction(Process.ProcessNode node) {
        if (node.getData() == null || !(node.getData().get("step") instanceof Map<?, ?> step)) return null;
        String action = asString(step.get("action"));
        return action == null || action.isBlank() ? null : action.trim().toLowerCase(Locale.ROOT);
    }

    private static void skip(Map<String, DerivedNutrition.Skipped> skipped, String name, SkipReason reason) {
        skipped.computeIfAbsent(name.toLowerCase(Locale.ROOT) + "|" + reason, key -> {
            DerivedNutrition.Skipped entry = new DerivedNutrition.Skipped();
            entry.setName(name);
            entry.setReason(reason);
            return entry;
        });
    }

    private static void add(Values total, IngredientNutrition n, double factor) {
        total.setCalories(total.getCalories() + orZero(n.getKcal()) * factor);
        total.setProteinGrams(total.getProteinGrams() + orZero(n.getProteinG()) * factor);
        total.setCarbohydratesGrams(total.getCarbohydratesGrams() + orZero(n.getCarbsG()) * factor);
        total.setFatGrams(total.getFatGrams() + orZero(n.getFatG()) * factor);
        total.setFiberGrams(total.getFiberGrams() + orZero(n.getFiberG()) * factor);
        total.setSodiumMilligrams(total.getSodiumMilligrams() + orZero(n.getSodiumMg()) * factor);
    }

    private static Values divide(Values total, int servings) {
        Values each = new Values();
        each.setCalories(total.getCalories() / servings);
        each.setProteinGrams(total.getProteinGrams() / servings);
        each.setCarbohydratesGrams(total.getCarbohydratesGrams() / servings);
        each.setFatGrams(total.getFatGrams() / servings);
        each.setFiberGrams(total.getFiberGrams() / servings);
        each.setSodiumMilligrams(total.getSodiumMilligrams() / servings);
        round(each);
        return each;
    }

    private static void round(Values v) {
        v.setCalories(Math.round(v.getCalories()));
        v.setProteinGrams(oneDecimal(v.getProteinGrams()));
        v.setCarbohydratesGrams(oneDecimal(v.getCarbohydratesGrams()));
        v.setFatGrams(oneDecimal(v.getFatGrams()));
        v.setFiberGrams(oneDecimal(v.getFiberGrams()));
        v.setSodiumMilligrams(Math.round(v.getSodiumMilligrams()));
    }

    private static double oneDecimal(double value) {
        return Math.round(value * 10d) / 10d;
    }

    private static double orZero(Double value) {
        return value == null ? 0d : value;
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
