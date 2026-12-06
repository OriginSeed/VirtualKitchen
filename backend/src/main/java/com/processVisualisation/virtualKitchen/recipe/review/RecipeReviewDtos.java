package com.processVisualisation.virtualKitchen.recipe.review;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/** Request and response shapes of the recipe review endpoints. */
public final class RecipeReviewDtos {

    /** Longest review comment (mirrored in the frontend). */
    public static final int COMMENT_MAX = 1000;

    private RecipeReviewDtos() {
    }

    /** The caller's rating and optional comment. */
    public record SaveRequest(
            @Min(value = 1, message = "Choose between 1 and 5 stars.")
            @Max(value = 5, message = "Choose between 1 and 5 stars.") int rating,
            @Size(max = COMMENT_MAX, message = "Keep the comment under " + COMMENT_MAX + " characters.") String comment) {
    }

    /**
     * A review as readers see it: the author's short display name only (never their id or email), and whether it
     * is the caller's own.
     */
    public record ReviewView(String id, String authorName, int rating, String comment, boolean mine,
                             LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    /**
     * A recipe's ratings: the average (0 when there are none), how many, the caller's own review (null if none),
     * whether the caller may review it (signed in and not the owner), and the newest reviews.
     */
    public record Summary(double average, long count, ReviewView mine, boolean canReview, List<ReviewView> reviews) {
    }
}
