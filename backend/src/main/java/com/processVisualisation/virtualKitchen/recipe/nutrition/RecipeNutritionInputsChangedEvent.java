package com.processVisualisation.virtualKitchen.recipe.nutrition;

/**
 * Published when something a recipe's derived nutrition depends on changed: one of its processes was
 * created, updated, copied or deleted, or its servings changed.
 */
public record RecipeNutritionInputsChangedEvent(Long recipeId) {
}
