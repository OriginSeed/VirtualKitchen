package com.processVisualisation.virtualKitchen.recipe.repository;

import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;

import java.util.Map;
import java.util.Optional;

/**
 * Changes to parts of a stored recipe that leave the rest of it alone.
 * <p>
 * An existing recipe is never saved as a whole: that would write back an old copy of everything another tab or
 * device changed since it was read, erase the fields the mapping only reads (the save counter and the calculated
 * nutrition), and bring back a recipe that was deleted meanwhile.
 */
public interface RecipeTemplateUpdates {

    /**
     * Sets {@code fields} (a null value removes that field) and the time of the change, only while {@code ownerId}
     * owns the recipe.
     *
     * @param fields values by field name of {@link RecipeTemplate}
     * @return the recipe afterwards; empty if it no longer exists
     */
    Optional<RecipeTemplate> setFields(Long recipeId, Long ownerId, Map<String, Object> fields);
}
