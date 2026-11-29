package com.processVisualisation.virtualKitchen.recipe.dto;

import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Response payload representing a persisted recipe template, including its
 * ownership, {@link Visibility} setting and creation/update timestamps.
 */
@Data
@Builder
public class RecipeTemplateResponseDTO {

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
    private String versionLabel;
    /** Whether this is the recipe's main version. */
    private Boolean primaryVersion;
    /** How many versions the recipe has. Populated by the recipe list endpoints only. */
    private Integer versionCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /**
     * The recipe's thumbnail (its latest generated step visual), or null when it has none and
     * {@link #fallbackIcon} should be shown. Populated by the recipe list endpoints only.
     */
    private String thumbnailUrl;

    /** The default recipe icon to show when {@link #thumbnailUrl} is null. Populated with {@link #thumbnailUrl}. */
    private String fallbackIcon;
}
