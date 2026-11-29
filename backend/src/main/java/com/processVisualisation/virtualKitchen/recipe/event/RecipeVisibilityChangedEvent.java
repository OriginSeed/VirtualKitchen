package com.processVisualisation.virtualKitchen.recipe.event;

import com.processVisualisation.virtualKitchen.recipe.model.Visibility;

/**
 * Published after the owner changes a recipe's visibility (which applies to every version in its group).
 *
 * @param versionGroupId the recipe's version group
 * @param visibility     the new visibility
 */
public record RecipeVisibilityChangedEvent(Long versionGroupId, Visibility visibility) {
}
