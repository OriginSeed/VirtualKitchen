package com.processVisualisation.virtualKitchen.recipe.dto;

import jakarta.validation.constraints.Size;
import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import lombok.Data;

/**
 * Request payload for updating an existing recipe template's name and description. Either may be left out (null):
 * it then stays as it is. An empty description removes it; an empty name is refused by the service.
 */
@Data
public class RecipeTemplateUpdateDTO {

    @Size(max = InputLimits.NAME, message = "Name can be at most " + InputLimits.NAME + " characters")
    private String name;

    @Size(max = InputLimits.DESCRIPTION, message = "Description can be at most " + InputLimits.DESCRIPTION + " characters")
    private String description;
}
