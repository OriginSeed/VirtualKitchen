package com.processVisualisation.virtualKitchen.recipe.share;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * A public share link to a recipe. The link names the recipe's version group, never a recipe id (ids are
 * sequential and guessable), and always opens the group's main version. One link is active per recipe at a time:
 * everyone who shares the recipe gets the same one. Making the recipe private revokes it, so a later share of the
 * public recipe gets a new token and old links stay dead.
 */
@Data
@Document(collection = "recipe_share_links")
public class RecipeShareLink {

    @Id
    private String id;

    /** Random, URL-safe and unguessable (128 bits). */
    @Indexed(unique = true)
    private String token;

    @Indexed
    private Long versionGroupId;

    /** Who first shared the recipe. */
    private Long createdBy;

    private LocalDateTime createdAt;

    /** When the link stopped working; null while active. */
    private LocalDateTime revokedAt;

    public boolean isActive() {
        return revokedAt == null;
    }
}
