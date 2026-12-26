package com.processVisualisation.virtualKitchen.recipe.review;

import com.processVisualisation.virtualKitchen.auth.event.UserDeletedEvent;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipe.review.RecipeReviewDtos.ReviewView;
import com.processVisualisation.virtualKitchen.recipe.review.RecipeReviewDtos.Summary;
import com.processVisualisation.virtualKitchen.recipe.review.RecipeReviewRepository.RatingStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Readers' ratings and comments on recipes: anyone who can read a recipe can see them; any signed-in reader
 * other than the owner can leave one review (1-5 stars, optional comment), change it or remove it; the owner can
 * remove any review on their recipe. A user's reviews are erased with their account.
 */
@Service
public class RecipeReviewService {

    private static final Logger log = LoggerFactory.getLogger(RecipeReviewService.class);

    private final RecipeReviewRepository reviews;
    private final RecipeTemplateRepository recipes;
    private final UserRepository users;

    public RecipeReviewService(RecipeReviewRepository reviews, RecipeTemplateRepository recipes, UserRepository users) {
        this.reviews = reviews;
        this.recipes = recipes;
        this.users = users;
    }

    /**
     * A recipe's rating summary and newest reviews, as {@code userId} (null when signed out) sees them.
     *
     * @throws NoSuchElementException      if the recipe doesn't exist
     * @throws RecipeAccessDeniedException if the caller can't read the recipe
     */
    public Summary summary(Long recipeId, Long userId) {
        return summaryOf(requireReadable(recipeId, userId), userId);
    }

    /**
     * Creates or replaces the caller's review of a recipe they can read but don't own.
     *
     * @throws IllegalArgumentException    if the rating isn't 1-5 or the comment is too long
     * @throws RecipeAccessDeniedException if the caller owns the recipe or can't read it
     */
    public Summary saveMine(Long recipeId, Long userId, int rating, String comment) {
        RecipeTemplate recipe = requireReadable(recipeId, userId);
        if (recipe.isOwnedBy(userId)) {
            throw new RecipeAccessDeniedException("You can't rate your own recipe; add Chef's notes instead");
        }
        if (rating < 1 || rating > 5) {
            throw new IllegalArgumentException("Choose between 1 and 5 stars.");
        }
        String cleanComment = comment == null || comment.isBlank() ? null : comment.strip();
        if (cleanComment != null && cleanComment.length() > RecipeReviewDtos.COMMENT_MAX) {
            throw new IllegalArgumentException("Keep the comment under " + RecipeReviewDtos.COMMENT_MAX + " characters.");
        }
        try {
            store(recipe, userId, rating, cleanComment);
        } catch (DuplicateKeyException savedMeanwhile) {
            // Sent twice at once: the first one made the review, so this one changes it.
            store(recipe, userId, rating, cleanComment);
        }
        return summaryOf(recipe, userId);
    }

    private void store(RecipeTemplate recipe, Long userId, int rating, String comment) {
        LocalDateTime now = LocalDateTime.now();
        RecipeReview review = reviews.findByRecipeGroupIdAndUserId(recipe.groupId(), userId).orElseGet(() -> {
            RecipeReview created = new RecipeReview();
            created.setRecipeGroupId(recipe.groupId());
            created.setUserId(userId);
            created.setCreatedAt(now);
            return created;
        });
        boolean isNew = review.getId() == null;
        review.setRating(rating);
        review.setComment(comment);
        review.setUpdatedAt(now);
        reviews.save(review);
        log.info("event=recipe_review_saved recipeId={} userId={} rating={} hasComment={} created={}",
                recipe.getId(), userId, rating, comment != null, isNew);
    }

    /** Removes the caller's own review of a recipe, if they have one. */
    public Summary deleteMine(Long recipeId, Long userId) {
        RecipeTemplate recipe = requireReadable(recipeId, userId);
        reviews.findByRecipeGroupIdAndUserId(recipe.groupId(), userId).ifPresent(review -> {
            reviews.delete(review);
            log.info("event=recipe_review_deleted recipeId={} userId={} byOwner=false", recipeId, userId);
        });
        return summaryOf(recipe, userId);
    }

    /**
     * Removes any review on a recipe the caller owns.
     *
     * @throws RecipeAccessDeniedException if the caller doesn't own the recipe
     * @throws NoSuchElementException      if no such review is on this recipe
     */
    public Summary deleteReview(Long recipeId, String reviewId, Long userId) {
        RecipeTemplate recipe = recipes.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        if (!recipe.isOwnedBy(userId)) {
            throw new RecipeAccessDeniedException("Only the recipe's owner can remove reviews");
        }
        RecipeReview review = reviewId == null || reviewId.length() > 64 ? null
                : reviews.findById(reviewId).orElse(null);
        if (review == null || !recipe.groupId().equals(review.getRecipeGroupId())) {
            throw new NoSuchElementException("Review not found");
        }
        reviews.delete(review);
        log.info("event=recipe_review_deleted recipeId={} userId={} byOwner=true", recipeId, userId);
        return summaryOf(recipe, userId);
    }

    /** A deleted account takes its reviews with it. */
    @EventListener
    public void onUserDeleted(UserDeletedEvent event) {
        if (event.userId() == null) {
            return;
        }
        long deleted = reviews.deleteByUserId(event.userId());
        if (deleted > 0) {
            log.info("event=recipe_reviews_erased userId={} count={}", event.userId(), deleted);
        }
    }

    private Summary summaryOf(RecipeTemplate recipe, Long userId) {
        Long groupId = recipe.groupId();
        List<RatingStats> stats = reviews.ratingStats(groupId);
        double average = stats.isEmpty() ? 0 : Math.round(stats.get(0).average() * 10) / 10.0;
        long count = stats.isEmpty() ? 0 : stats.get(0).count();

        List<RecipeReview> newest = reviews.findTop50ByRecipeGroupIdOrderByUpdatedAtDesc(groupId);
        RecipeReview own = userId == null ? null : newest.stream()
                .filter(review -> userId.equals(review.getUserId()))
                .findFirst()
                .orElseGet(() -> reviews.findByRecipeGroupIdAndUserId(groupId, userId).orElse(null));

        Set<Long> authorIds = newest.stream().map(RecipeReview::getUserId).collect(Collectors.toSet());
        if (own != null) {
            authorIds.add(own.getUserId());
        }
        Map<Long, String> names = displayNames(authorIds);

        List<ReviewView> views = newest.stream().map(review -> view(review, userId, names)).toList();
        boolean canReview = userId != null && !recipe.isOwnedBy(userId);
        return new Summary(average, count, own == null ? null : view(own, userId, names), canReview, views);
    }

    private Map<Long, String> displayNames(Set<Long> userIds) {
        Map<Long, String> names = new HashMap<>();
        if (userIds.isEmpty()) {
            return names;
        }
        for (User user : users.findAllById(userIds)) {
            names.put(user.getId(), shortName(user.getName()));
        }
        return names;
    }

    /** "Priya Sharma" becomes "Priya S." so reviews don't publish a reader's full name. */
    static String shortName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "A cook";
        }
        String[] parts = fullName.strip().split("\\s+");
        if (parts.length == 1) {
            return parts[0];
        }
        return parts[0] + " " + Character.toUpperCase(parts[parts.length - 1].charAt(0)) + ".";
    }

    private static ReviewView view(RecipeReview review, Long userId, Map<Long, String> names) {
        return new ReviewView(review.getId(), names.getOrDefault(review.getUserId(), "A cook"), review.getRating(),
                review.getComment(), userId != null && userId.equals(review.getUserId()),
                review.getCreatedAt(), review.getUpdatedAt());
    }

    private RecipeTemplate requireReadable(Long recipeId, Long userId) {
        RecipeTemplate recipe = recipes.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        if (!recipe.isReadableBy(userId)) {
            throw new RecipeAccessDeniedException("You do not have permission to view this recipe");
        }
        return recipe;
    }
}
