package com.processVisualisation.virtualKitchen.ai.nutrition;

import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

/** Prompts for estimating several catalog ingredients' average nutrition in one call. */
@Component
public class IngredientNutritionPromptBuilder {

    static final String SYSTEM_PROMPT = """
            You are a food-composition expert. For each cooking ingredient you are given, estimate its average
            nutrient content per 100 g of its RAW, EDIBLE portion (as bought and prepared for cooking: peeled,
            trimmed, without bones, shells or pits), the way food-composition tables such as USDA FoodData
            Central report it.

            Rules:
            - Use typical values for the most common form of the ingredient sold to home cooks; for a dried
              product (rice, lentils, pasta, flour, spices) give the DRY values, not cooked.
            - kcal: energy in kilocalories.
            - proteinG, fatG: grams.
            - carbsG: TOTAL carbohydrate in grams, INCLUDING fiber and sugars.
            - fiberG: dietary fiber in grams (part of carbsG).
            - sodiumMg: sodium in milligrams (table salt is about 38,700 mg).
            - alcoholG: grams of alcohol, 0 for non-alcoholic ingredients.
            - The energy must agree with the macronutrients (about 4 kcal/g protein and carbohydrate,
              9 kcal/g fat, 7 kcal/g alcohol).
            - confidence: 0 to 1, how well-defined this ingredient's composition is (1 for a standard staple,
              lower for a vague or highly variable item such as a brand-specific sauce).
            Answer with a single JSON object {"ingredients": [...]} holding exactly one entry per ingredient
            you were given, each with the keys id (the ingredient's id, unchanged), kcal, proteinG, carbsG,
            fatG, fiberG, sodiumMg, alcoholG, confidence. No other text.""";

    public String systemPrompt() {
        return SYSTEM_PROMPT;
    }

    public String userPrompt(List<Ingredient> ingredients) {
        StringBuilder prompt = new StringBuilder("Ingredients:");
        for (Ingredient ingredient : ingredients) {
            prompt.append("\n- id ").append(ingredient.getId()).append(": ").append(ingredient.getName().trim());
            StringBuilder details = new StringBuilder();
            if (StringUtils.hasText(ingredient.getCategory())) {
                details.append("category ").append(ingredient.getCategory());
            }
            if (ingredient.getAliases() != null && !ingredient.getAliases().isEmpty()) {
                if (!details.isEmpty()) details.append("; ");
                details.append("also known as ").append(String.join(", ", ingredient.getAliases()));
            }
            if (StringUtils.hasText(ingredient.getDescription())) {
                if (!details.isEmpty()) details.append("; ");
                details.append(ingredient.getDescription().trim());
            }
            if (!details.isEmpty()) prompt.append(" (").append(details).append(')');
        }
        return prompt.toString();
    }

    /** Asks again for only the ingredients whose first answer was missing or rejected, saying why. */
    public String retryPrompt(List<Ingredient> ingredients, Map<Long, List<String>> errorsById) {
        StringBuilder prompt = new StringBuilder(userPrompt(ingredients))
                .append("\n\nYour previous answer for these ingredients was rejected:");
        for (Ingredient ingredient : ingredients) {
            List<String> errors = errorsById.getOrDefault(ingredient.getId(), List.of("missing from the answer"));
            prompt.append("\n- id ").append(ingredient.getId()).append(": ").append(String.join("; ", errors));
        }
        return prompt.append("\n\nAnswer again with corrected values for each of them, as a single JSON object.").toString();
    }
}
