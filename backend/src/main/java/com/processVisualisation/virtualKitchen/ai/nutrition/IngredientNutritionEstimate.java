package com.processVisualisation.virtualKitchen.ai.nutrition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The model's estimate of one ingredient's nutrition per 100 g raw edible portion, as parsed from its
 * JSON answer. {@code id} is the catalog ingredient id the estimate answers for (several ingredients
 * are estimated in one call). {@code carbsG} is total carbohydrate including fiber (the USDA convention).
 */
public record IngredientNutritionEstimate(Long id, Double kcal, Double proteinG, Double carbsG, Double fatG, Double fiberG,
                                          Double sodiumMg, Double alcoholG, Double confidence) {

    static final String SCHEMA_NAME = "ingredient_nutrition_batch";

    /** An estimate not tied to an id (tests, single-ingredient use). */
    public IngredientNutritionEstimate(Double kcal, Double proteinG, Double carbsG, Double fatG, Double fiberG,
                                       Double sodiumMg, Double alcoholG, Double confidence) {
        this(null, kcal, proteinG, carbsG, fatG, fiberG, sodiumMg, alcoholG, confidence);
    }

    /** The model's whole answer: one estimate per requested ingredient. */
    public record Batch(List<IngredientNutritionEstimate> ingredients) {
    }

    /** Plausibility checks; an empty list means the estimate can be stored. */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        requireValue("kcal", kcal, 0, 900, errors);
        requireValue("proteinG", proteinG, 0, 100, errors);
        requireValue("carbsG", carbsG, 0, 100, errors);
        requireValue("fatG", fatG, 0, 100, errors);
        requireValue("fiberG", fiberG, 0, 100, errors);
        requireValue("sodiumMg", sodiumMg, 0, 40_000, errors);
        if (alcoholG != null && (alcoholG < 0 || alcoholG > 100)) errors.add("alcoholG must be between 0 and 100");
        if (!errors.isEmpty()) return errors;

        double alcohol = alcoholG == null ? 0 : alcoholG;
        if (proteinG + carbsG + fatG + alcohol > 101) {
            errors.add("proteinG + carbsG + fatG + alcoholG is more than 100 g per 100 g");
        }
        if (fiberG > carbsG + 0.5) {
            errors.add("fiberG must be included in carbsG (total carbohydrate), so it can't exceed it");
        }
        // Atwater factors: 4 kcal/g protein and available carbohydrate, 9 fat, 7 alcohol, ~2 fiber.
        double expected = 4 * proteinG + 4 * Math.max(0, carbsG - fiberG) + 9 * fatG + 7 * alcohol + 2 * fiberG;
        if (Math.abs(kcal - expected) > Math.max(25, expected * 0.25)) {
            errors.add(String.format("kcal %.0f doesn't match the macronutrients (about %.0f kcal expected)", kcal, expected));
        }
        return errors;
    }

    /** Confidence clamped to 0..1 (0.5 when the model gave none). */
    public double clampedConfidence() {
        if (confidence == null || confidence.isNaN()) return 0.5;
        return Math.max(0, Math.min(1, confidence));
    }

    private static void requireValue(String name, Double value, double min, double max, List<String> errors) {
        if (value == null || value.isNaN() || value.isInfinite()) {
            errors.add(name + " is required");
        } else if (value < min || value > max) {
            errors.add(name + " must be between " + (long) min + " and " + (long) max);
        }
    }

    private static final List<String> FIELDS =
            List.of("id", "kcal", "proteinG", "carbsG", "fatG", "fiberG", "sodiumMg", "alcoholG", "confidence");

    /** JSON schema for structured output: {@code {"ingredients": [ {id, kcal, ...}, ... ]}}. */
    static Map<String, Object> jsonSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (String field : FIELDS) {
            properties.put(field, Map.of("type", "id".equals(field) ? "integer" : "number"));
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "object");
        item.put("properties", properties);
        item.put("required", FIELDS);
        item.put("additionalProperties", false);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", Map.of("ingredients", Map.of("type", "array", "items", item)));
        schema.put("required", List.of("ingredients"));
        schema.put("additionalProperties", false);
        return schema;
    }
}
