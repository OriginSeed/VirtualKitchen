package com.processVisualisation.virtualKitchen.recipe.review;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * One reader's rating (1-5 stars) and optional comment on a recipe. A user has at most one review per recipe,
 * kept against the recipe's version group so it stays with the recipe when the owner switches its main version.
 */
@Data
@Document(collection = "recipe_reviews")
@CompoundIndexes({
        @CompoundIndex(name = "group_user", def = "{'recipeGroupId': 1, 'userId': 1}", unique = true),
        @CompoundIndex(name = "group_updated", def = "{'recipeGroupId': 1, 'updatedAt': -1}")
})
public class RecipeReview {

    @Id
    private String id;

    /** The reviewed recipe's version group id ({@code RecipeTemplate.groupId()}). */
    private Long recipeGroupId;

    private Long userId;

    private int rating;

    /** Optional; null when the reader left stars only. */
    private String comment;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
