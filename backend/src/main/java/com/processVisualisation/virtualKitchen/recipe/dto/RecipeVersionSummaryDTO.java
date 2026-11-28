package com.processVisualisation.virtualKitchen.recipe.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/** One entry of a recipe's version list: enough to show and switch to it. */
@Data
@Builder
public class RecipeVersionSummaryDTO {
    /** The version's own recipe id: open it at {@code /recipes/{id}}. */
    private Long id;
    private Integer versionNumber;
    private String versionLabel;
    /** Whether this is the recipe's main version. */
    private Boolean primaryVersion;
    /** The version this one was copied from; null when started empty or the first version. */
    private Long createdFromVersionId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
