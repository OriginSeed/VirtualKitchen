package com.processVisualisation.virtualKitchen.recipe.dto;

import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Request to add a version to a recipe. */
@Data
public class CreateRecipeVersionRequestDTO {

    /** What the new version starts from. */
    public enum Source {
        /** A copy of the recipe's newest version. */
        LATEST,
        /** A copy of the version the request is made on ({@code /recipes/{recipeId}/versions}). */
        THIS_VERSION,
        /** Keeps the name, description and ingredients; the process flow starts empty. */
        EMPTY
    }

    @NotNull(message = "source is required")
    private Source source;

    /** Optional name for the new version. */
    @Size(max = InputLimits.NAME, message = "Version label is too long (at most " + InputLimits.NAME + " characters)")
    private String label;
}
