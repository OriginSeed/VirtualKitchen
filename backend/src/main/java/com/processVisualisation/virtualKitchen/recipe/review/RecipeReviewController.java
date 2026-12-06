package com.processVisualisation.virtualKitchen.recipe.review;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.logging.LogAction;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import com.processVisualisation.virtualKitchen.recipe.review.RecipeReviewDtos.SaveRequest;
import com.processVisualisation.virtualKitchen.recipe.review.RecipeReviewDtos.Summary;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/** Readers' ratings and comments on a recipe. Every endpoint answers with the recipe's updated summary. */
@RestController
@LogAction("recipe_review")
@RequestMapping("/api/v1/recipes/{recipeId}/reviews")
public class RecipeReviewController {

    private final RecipeReviewService service;

    public RecipeReviewController(RecipeReviewService service) {
        this.service = service;
    }

    /** The recipe's average rating, review count, the caller's own review and the newest reviews. */
    @GetMapping
    public ApiResponse<Summary> list(@PathVariable Long recipeId) {
        return ok(service.summary(recipeId, optionalUserId()), "fetched");
    }

    /** Creates or replaces the caller's review. */
    @PutMapping("/mine")
    public ApiResponse<Summary> saveMine(@PathVariable Long recipeId, @Valid @RequestBody SaveRequest request) {
        return ok(service.saveMine(recipeId, CurrentUser.requireUserId(), request.rating(), request.comment()), "saved");
    }

    /** Removes the caller's own review. */
    @DeleteMapping("/mine")
    public ApiResponse<Summary> deleteMine(@PathVariable Long recipeId) {
        return ok(service.deleteMine(recipeId, CurrentUser.requireUserId()), "deleted");
    }

    /** The recipe's owner removes someone's review. */
    @DeleteMapping("/{reviewId}")
    public ApiResponse<Summary> deleteReview(@PathVariable Long recipeId, @PathVariable String reviewId) {
        return ok(service.deleteReview(recipeId, reviewId, CurrentUser.requireUserId()), "deleted");
    }

    private static Long optionalUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof Long userId ? userId : null;
    }

    private static <T> ApiResponse<T> ok(T data, String message) {
        return ApiResponse.<T>builder().success(true).message(message).data(data).timestamp(LocalDateTime.now()).build();
    }
}
