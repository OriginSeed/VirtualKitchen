package com.processVisualisation.virtualKitchen.store.catalog;

import java.util.Set;

/**
 * Published when a recipe's nutrition was calculated and some of the catalog ingredients it uses have no
 * nutrition yet, so they can be estimated together in one batch.
 */
public record IngredientNutritionMissingEvent(Long recipeId, Set<Long> ingredientIds) {
}
