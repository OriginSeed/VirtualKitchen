package com.processVisualisation.virtualKitchen.recipe.nutrition;

import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition;
import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition.SkipReason;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.model.IngredientNutrition;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeNutritionCalculatorTest {

    private static final long RICE = 1, OIL = 2, SALT = 3, CHICKEN = 4, EGG = 5, PEPPER = 6;
    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");

    private final RecipeNutritionCalculator calculator = new RecipeNutritionCalculator(UnitConversionService.withDefaults());

    @Test
    void sumsRawWeightsAcrossUnitsAndDividesPerServing() {
        // 200 g rice (360 kcal/100 g) + 2 tbsp oil (30 ml ~ 30 g at the default density, 884 kcal/100 g)
        Process main = process(10, "Main",
                step("s1", "boil", line(RICE, 200, "g")),
                step("s2", "saute", line(OIL, 2, "tbsp")));

        DerivedNutrition result = calculator.calculate(List.of(main), catalog(), 2, NOW);

        assertEquals(Math.round(720 + 265.2), result.getTotal().getCalories(), 0.001);
        assertEquals(14.0 + 0, result.getTotal().getProteinGrams(), 0.001);
        assertEquals(1.2 + 30.0, result.getTotal().getFatGrams(), 0.001);
        assertEquals(493, result.getPerServing().getCalories(), 0.001);
        assertEquals(2, result.getServings());
        assertEquals(1d, result.getCoverage());
        assertTrue(result.isComplete());
        assertEquals(NOW, result.getComputedAt());
    }

    @Test
    void deepFryingCountsOnlyTheAbsorbedOil() {
        Process main = process(10, "Main", step("s1", "deep-fry", line(OIL, 1000, "g"), line(CHICKEN, 500, "g")));

        DerivedNutrition result = calculator.calculate(List.of(main), catalog(), null, NOW);

        // 1000 g oil * 0.15 = 150 g oil (1326 kcal) + 500 g chicken (600 kcal)
        assertEquals(1326 + 600, result.getTotal().getCalories(), 0.001);
        assertNull(result.getPerServing());
    }

    @Test
    void saltInBoilingWaterIsMostlyDrainedAway() {
        Process main = process(10, "Main", step("s1", "boil", line(SALT, 20, "g")));

        DerivedNutrition result = calculator.calculate(List.of(main), catalog(), null, NOW);

        // 20 g salt = 7740 mg sodium; 15% absorbed
        assertEquals(Math.round(7740 * 0.15), result.getTotal().getSodiumMilligrams(), 0.001);
    }

    @Test
    void skipsWhatCantBeWeighedAndReportsCoverage() {
        Map<String, Object> custom = line("custom", 1, "g");
        custom.put("customIngredientName", "Grandma's spice mix");
        Process main = process(10, "Main", step("s1", "mix",
                line(RICE, 100, "g"),
                custom,
                line(PEPPER, null, "to-taste"),
                line(EGG, 2, "piece"),
                line(999, 10, "g")));

        DerivedNutrition result = calculator.calculate(List.of(main), catalog(), null, NOW);

        assertEquals(5, result.getTotalLines());
        assertEquals(1, result.getCountedLines());
        assertEquals(0.2, result.getCoverage(), 0.0001);
        assertEquals(List.of(SkipReason.CUSTOM_INGREDIENT, SkipReason.NO_QUANTITY, SkipReason.NUTRITION_PENDING,
                SkipReason.UNKNOWN_INGREDIENT), result.getSkipped().stream().map(DerivedNutrition.Skipped::getReason).toList());
        assertFalse(result.isComplete(), "egg nutrition is still being estimated");
        assertEquals(360, result.getTotal().getCalories(), 0.001);
    }

    @Test
    void countsEachProcessOnceAndFlagsDefaultUnitWeights() {
        Process main = process(10, "Main", step("s1", "mix", line(CHICKEN, 1, "fillet")));

        DerivedNutrition result = calculator.calculate(List.of(main, main), catalog(), null, NOW);

        assertEquals(180, result.getTotal().getCalories(), 0.001); // one 150 g fillet, counted once
        assertEquals(List.of("Chicken breast"), result.getLowConfidence());
    }

    @Test
    void emptyRecipeIsFullyCoveredWithZeroTotals() {
        DerivedNutrition result = calculator.calculate(List.of(), Map.of(), 4, NOW);

        assertEquals(0, result.getTotalLines());
        assertEquals(1d, result.getCoverage());
        assertEquals(0, result.getPerServing().getCalories(), 0.001);
    }

    @Test
    void plainWaterCountsAsZeroWithOrWithoutAnAmount() {
        Map<Long, Ingredient> catalog = catalog();
        IngredientNutrition failed = new IngredientNutrition();
        failed.setStatus(IngredientNutrition.Status.FAILED);
        catalog.put(7L, ingredient(7, "Water", "liquids", failed));
        catalog.put(8L, ingredient(8, "Coconut water", "liquids", null));
        Process main = process(10, "Main", step("s1", "mix",
                line(RICE, 100, "g"), line(7, 2, "tbsp"), line(7, null, null)));

        DerivedNutrition result = calculator.calculate(List.of(main), catalog, null, NOW);

        assertEquals(3, result.getCountedLines());
        assertEquals(1d, result.getCoverage());
        assertTrue(result.getSkipped().isEmpty());
        assertEquals(360, result.getTotal().getCalories(), 0.001);
        assertFalse(RecipeNutritionCalculator.isPlainWater(catalog.get(8L)), "coconut water has nutrition of its own");
    }

    // --- fixtures ---

    private static Map<Long, Ingredient> catalog() {
        Map<Long, Ingredient> catalog = new LinkedHashMap<>();
        catalog.put(RICE, ingredient(RICE, "Rice", "rice", ready(360, 7, 79, 0.6, 1.3, 5)));
        catalog.put(OIL, ingredient(OIL, "Sunflower oil", "oils-fats", ready(884, 0, 0, 100, 0, 0)));
        catalog.put(SALT, ingredient(SALT, "Salt", "salt-seasonings", ready(0, 0, 0, 0, 0, 38700)));
        catalog.put(CHICKEN, ingredient(CHICKEN, "Chicken breast", "meat", ready(120, 22.5, 0, 2.6, 0, 45)));
        IngredientNutrition pending = new IngredientNutrition();
        pending.setStatus(IngredientNutrition.Status.PENDING);
        catalog.put(EGG, ingredient(EGG, "Egg", "dairy-eggs", pending));
        catalog.put(PEPPER, ingredient(PEPPER, "Black pepper", "spices", ready(251, 10, 64, 3.3, 25, 20)));
        return catalog;
    }

    private static IngredientNutrition ready(double kcal, double protein, double carbs, double fat, double fiber, double sodium) {
        IngredientNutrition n = new IngredientNutrition();
        n.setKcal(kcal);
        n.setProteinG(protein);
        n.setCarbsG(carbs);
        n.setFatG(fat);
        n.setFiberG(fiber);
        n.setSodiumMg(sodium);
        n.setConfidence(0.9);
        n.setSource(IngredientNutrition.Source.AI);
        n.setStatus(IngredientNutrition.Status.READY);
        return n;
    }

    private static Ingredient ingredient(long id, String name, String category, IngredientNutrition nutrition) {
        Ingredient ingredient = new Ingredient();
        ingredient.setId(id);
        ingredient.setName(name);
        ingredient.setCategory(category);
        ingredient.setNutrition(nutrition);
        return ingredient;
    }

    private static Map<String, Object> line(Object ingredientId, Number quantity, String unit) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("ingredientId", String.valueOf(ingredientId));
        line.put("quantity", quantity);
        line.put("unit", unit);
        return line;
    }

    @SafeVarargs
    private static Process.ProcessNode step(String id, String action, Map<String, Object>... lines) {
        Map<String, Object> actionOn = new LinkedHashMap<>();
        actionOn.put("ingredients", new ArrayList<>(List.of(lines)));
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("action", action);
        step.put("actionOn", actionOn);
        Process.ProcessNode node = new Process.ProcessNode();
        node.setId(id);
        node.setKind(ProcessNodeKind.STEP);
        node.setData(new LinkedHashMap<>(Map.of("step", step)));
        return node;
    }

    private static Process process(long id, String name, Process.ProcessNode... nodes) {
        Process process = new Process();
        process.setId(id);
        process.setRecipeId(1L);
        process.setName(name);
        process.setNodes(new ArrayList<>(List.of(nodes)));
        return process;
    }
}
