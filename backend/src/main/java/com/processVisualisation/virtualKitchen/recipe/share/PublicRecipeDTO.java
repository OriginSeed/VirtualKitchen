package com.processVisualisation.virtualKitchen.recipe.share;

import java.util.List;

/**
 * The read-only view of a shared public recipe, for anyone with its share link, signed in or not. It carries only
 * what the recipe page shows: no ids, owner email or version internals.
 *
 * @param token        the share token (to share it again)
 * @param shareUrl     the URL to post
 * @param name         the recipe's name
 * @param description  its description; may be null
 * @param imageUrl     the finished-dish picture; null when there is none
 * @param authorName   the author's first name; null when unknown
 * @param ingredients  the ingredient list
 * @param preparation  preparation steps (from the recipe's preparation subprocess)
 * @param steps        the cooking steps, in order
 * @param nutrition    per-serving nutrition (or whole-recipe when no servings); null when unknown
 */
public record PublicRecipeDTO(
        String token,
        String shareUrl,
        String name,
        String description,
        String imageUrl,
        String authorName,
        List<Ingredient> ingredients,
        List<Step> preparation,
        List<Step> steps,
        Nutrition nutrition) {

    /** One ingredient line, such as "200 g Onion, diced". */
    public record Ingredient(String name, String amount, String preparation) {
    }

    /**
     * One step.
     *
     * @param number      1-based position
     * @param action      the action, such as "Saute"
     * @param instruction the instruction as prose; may be blank
     * @param ingredients the ingredient lines the step uses
     * @param duration    such as "5 minutes"; null when none
     * @param imageUrl    the step's picture; null when none
     */
    public record Step(int number, String action, String instruction, List<String> ingredients,
                       String duration, String imageUrl) {
    }

    public record Nutrition(Double calories, Double proteinGrams, Double carbohydratesGrams, Double fatGrams,
                            Double fiberGrams, Double sodiumMilligrams, Integer servings) {
    }
}
