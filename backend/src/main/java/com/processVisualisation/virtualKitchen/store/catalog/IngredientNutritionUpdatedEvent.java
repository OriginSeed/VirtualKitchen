package com.processVisualisation.virtualKitchen.store.catalog;

import java.util.Set;

/** Published when catalog ingredients' per-100 g nutrition became available or changed (one batch at a time). */
public record IngredientNutritionUpdatedEvent(Set<Long> ingredientIds) {
}
