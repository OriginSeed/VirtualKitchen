package com.processVisualisation.virtualKitchen.recipe.dto;

import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Response payload representing the new Recipe Tool's view of a recipe
 * (the existing {@code RecipeTemplate} entity): its base fields plus
 * ingredients, nutrition and the id of its MAIN process. Distinct from
 * {@link RecipeTemplateResponseDTO}, which only carries the base fields for
 * the pre-existing {@code /api/v1/process-templates} endpoints.
 */
@Data
@Builder
public class RecipeDetailResponseDTO {
    private Long id;
    private String name;
    private String description;
    private Long createdBy;
    private Visibility visibility;
    /** The public recipe this one was copied from; null if it wasn't copied. */
    private Long copiedFromRecipeId;
    /** The id shared by every version of this recipe. */
    private Long versionGroupId;
    private Integer versionNumber;
    /** The owner's name for this version; null if none. */
    private String versionLabel;
    /** Whether this is the recipe's main version (the one lists, Discover and other users see). */
    private Boolean primaryVersion;
    /** The version this one was copied from; null when started empty or the first version. */
    private Long createdFromVersionId;
    private List<RecipeIngredientDTO> ingredients;
    /** The author-entered nutrition only; each non-null field overrides the same field of {@link #derivedNutrition}. */
    private NutritionInfoDTO nutrition;
    /** Nutrition calculated from the steps' ingredients; null until first calculated. */
    private com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition derivedNutrition;
    /** The recipe's own default preparation guidance; null means the application's default text. */
    private String preparationNotes;
    /** The owner's tips for people cooking this recipe ("Chef's notes"); null if none. */
    private String ownerNotes;
    private Long mainProcessId;
    /** The recipe's current process revision (see {@code RecipeTemplate.processRevision}); 0 if never saved. */
    private Long processRevision;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
