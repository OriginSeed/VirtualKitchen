package com.processVisualisation.virtualKitchen.recipe.nutrition;

/**
 * Published when something a recipe's derived nutrition depends on changed: one of its processes was
 * created, updated, copied or deleted, or its servings changed.
 *
 * @param now true when the publisher answers with the new values and so has to wait for them; otherwise they are
 *            calculated in the background, so saving the steps doesn't take longer for it
 */
public record RecipeNutritionInputsChangedEvent(Long recipeId, boolean now) {

    public RecipeNutritionInputsChangedEvent(Long recipeId) {
        this(recipeId, false);
    }
}
