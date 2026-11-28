package com.processVisualisation.virtualKitchen.recipe.dto;

import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Request to rename a version; a blank label removes it. */
@Data
public class RecipeVersionLabelRequestDTO {

    @Size(max = InputLimits.NAME, message = "Version label is too long (at most " + InputLimits.NAME + " characters)")
    private String label;
}
