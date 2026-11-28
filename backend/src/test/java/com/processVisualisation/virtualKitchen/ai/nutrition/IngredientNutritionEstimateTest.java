package com.processVisualisation.virtualKitchen.ai.nutrition;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IngredientNutritionEstimateTest {

    @Test
    void acceptsConsistentStaples() {
        assertTrue(estimate(360, 7, 79, 0.6, 1.3, 5, 0).validate().isEmpty(), "white rice");
        assertTrue(estimate(884, 0, 0, 100, 0, 0, 0).validate().isEmpty(), "oil");
        assertTrue(estimate(0, 0, 0, 0, 0, 38700, 0).validate().isEmpty(), "salt");
        assertTrue(estimate(18, 0, 0.04, 0, 0, 2, 0).validate().isEmpty(), "vinegar: small energy without macros");
        assertTrue(estimate(83, 0.1, 2.6, 0, 0, 5, 10.6).validate().isEmpty(), "wine: energy from alcohol");
    }

    @Test
    void rejectsImplausibleAnswers() {
        assertTrue(estimate(100, 0, 0, 100, 0, 0, 0).validate().get(0).contains("doesn't match"), "oil at 100 kcal");
        assertTrue(estimate(400, 60, 60, 0, 0, 0, 0).validate().get(0).contains("more than 100 g"));
        assertTrue(estimate(300, 10, 5, 0, 20, 0, 0).validate().get(0).contains("fiberG"));
        assertTrue(estimate(-1, 0, 0, 0, 0, 0, 0).validate().get(0).contains("kcal"));
        assertTrue(new IngredientNutritionEstimate(null, 1d, 1d, 1d, 0d, 0d, 0d, 1d).validate().contains("kcal is required"));
    }

    @Test
    void parsesTheModelsJsonAndClampsConfidence() throws Exception {
        ObjectMapper mapper = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        IngredientNutritionEstimate.Batch batch = mapper.readValue("""
                {"ingredients":[{"id":7,"kcal":165,"proteinG":31,"carbsG":0,"fatG":3.6,"fiberG":0,"sodiumMg":74,
                "alcoholG":0,"confidence":1.4,"note":"x"}]}""",
                IngredientNutritionEstimate.Batch.class);
        IngredientNutritionEstimate parsed = batch.ingredients().get(0);

        assertEquals(7L, parsed.id());
        assertTrue(parsed.validate().isEmpty(), () -> parsed.validate().toString());
        assertEquals(1d, parsed.clampedConfidence());
    }

    private static IngredientNutritionEstimate estimate(double kcal, double protein, double carbs, double fat,
                                                        double fiber, double sodium, double alcohol) {
        return new IngredientNutritionEstimate(kcal, protein, carbs, fat, fiber, sodium, alcohol, 0.9);
    }
}
