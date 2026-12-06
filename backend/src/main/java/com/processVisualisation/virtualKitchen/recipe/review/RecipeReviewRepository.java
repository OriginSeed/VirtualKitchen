package com.processVisualisation.virtualKitchen.recipe.review;

import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface RecipeReviewRepository extends MongoRepository<RecipeReview, String> {

    Optional<RecipeReview> findByRecipeGroupIdAndUserId(Long recipeGroupId, Long userId);

    List<RecipeReview> findTop50ByRecipeGroupIdOrderByUpdatedAtDesc(Long recipeGroupId);

    /** The average rating and number of reviews of one recipe; empty when it has none. */
    @Aggregation(pipeline = {
            "{ '$match': { 'recipeGroupId': ?0 } }",
            "{ '$group': { '_id': null, 'average': { '$avg': '$rating' }, 'count': { '$sum': 1 } } }"
    })
    List<RatingStats> ratingStats(Long recipeGroupId);

    long deleteByUserId(Long userId);

    long deleteByRecipeGroupId(Long recipeGroupId);

    /** Result row of {@link #ratingStats}. */
    record RatingStats(double average, long count) {
    }
}
