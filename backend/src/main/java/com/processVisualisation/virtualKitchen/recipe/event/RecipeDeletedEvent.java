package com.processVisualisation.virtualKitchen.recipe.event;

import java.util.List;

/**
 * Published once recipes (a whole recipe with its versions, or one version) are deleted, so features that keep work
 * going for a recipe (AI runs) can end it: nobody can open the recipe any more to finish or discard it.
 *
 * @param recipeIds the deleted recipe documents
 * @param userId    their owner
 */
public record RecipeDeletedEvent(List<Long> recipeIds, Long userId) {
}
