package com.processVisualisation.virtualKitchen.recipe.nutrition;

import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition;
import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class EffectiveNutritionTest {

    @Test
    void manualFieldsWinAndTheRestComeFromThePerServingValues() {
        RecipeTemplate recipe = new RecipeTemplate();
        NutritionInfo manual = new NutritionInfo();
        manual.setCalories(500d);
        manual.setServings(2);
        recipe.setNutrition(manual);
        recipe.setDerivedNutrition(derived(800, 400, 30));

        NutritionInfo effective = EffectiveNutrition.of(recipe);

        assertEquals(500d, effective.getCalories());
        assertEquals(30d, effective.getProteinGrams());
        assertEquals(2, effective.getServings());
    }

    @Test
    void derivedWithNothingCountedLeavesTheManualValues() {
        RecipeTemplate recipe = new RecipeTemplate();
        NutritionInfo manual = new NutritionInfo();
        recipe.setNutrition(manual);
        recipe.setDerivedNutrition(new DerivedNutrition());

        assertSame(manual, EffectiveNutrition.of(recipe));
        assertNull(EffectiveNutrition.of(new RecipeTemplate()));
    }

    private static DerivedNutrition derived(double totalKcal, double servingKcal, double servingProtein) {
        DerivedNutrition derived = new DerivedNutrition();
        derived.setCountedLines(3);
        derived.getTotal().setCalories(totalKcal);
        DerivedNutrition.Values perServing = new DerivedNutrition.Values();
        perServing.setCalories(servingKcal);
        perServing.setProteinGrams(servingProtein);
        derived.setPerServing(perServing);
        return derived;
    }
}
