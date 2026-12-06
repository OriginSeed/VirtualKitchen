package com.processVisualisation.virtualKitchen.recipe.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Request body for setting the owner's "Chef's notes" on a recipe; null or blank removes them. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecipeOwnerNotesUpdateDTO {

    @Size(max = 2000, message = "notes must be at most 2000 characters")
    private String notes;
}
