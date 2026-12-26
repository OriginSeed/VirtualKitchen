package com.processVisualisation.virtualKitchen.recipe.review;

import com.processVisualisation.virtualKitchen.auth.event.UserDeletedEvent;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipe.review.RecipeReviewDtos.Summary;
import com.processVisualisation.virtualKitchen.recipe.review.RecipeReviewRepository.RatingStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecipeReviewServiceTest {

    private static final long OWNER = 1L;
    private static final long READER = 2L;

    private RecipeReviewRepository reviews;
    private RecipeTemplateRepository recipes;
    private UserRepository users;
    private RecipeReviewService service;
    private RecipeTemplate recipe;

    @BeforeEach
    void setUp() {
        reviews = mock(RecipeReviewRepository.class);
        recipes = mock(RecipeTemplateRepository.class);
        users = mock(UserRepository.class);
        service = new RecipeReviewService(reviews, recipes, users);

        recipe = new RecipeTemplate();
        recipe.setId(10L);
        recipe.setVersionGroupId(9L);
        recipe.setCreatedBy(OWNER);
        recipe.setVisibility(Visibility.PUBLIC);
        when(recipes.findById(10L)).thenReturn(Optional.of(recipe));
        when(reviews.findByRecipeGroupIdAndUserId(any(), any())).thenReturn(Optional.empty());
        when(reviews.findTop50ByRecipeGroupIdOrderByUpdatedAtDesc(9L)).thenReturn(List.of());
        when(reviews.ratingStats(9L)).thenReturn(List.of());
        when(reviews.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void readerSavesANewReviewAgainstTheVersionGroupWithTrimmedComment() {
        service.saveMine(10L, READER, 4, "  Lovely and quick  ");

        ArgumentCaptor<RecipeReview> saved = ArgumentCaptor.forClass(RecipeReview.class);
        verify(reviews).save(saved.capture());
        assertThat(saved.getValue().getRecipeGroupId()).isEqualTo(9L);
        assertThat(saved.getValue().getUserId()).isEqualTo(READER);
        assertThat(saved.getValue().getRating()).isEqualTo(4);
        assertThat(saved.getValue().getComment()).isEqualTo("Lovely and quick");
        assertThat(saved.getValue().getCreatedAt()).isNotNull();
    }

    @Test
    void savingAgainUpdatesTheExistingReview() {
        RecipeReview existing = new RecipeReview();
        existing.setId("r1");
        existing.setRecipeGroupId(9L);
        existing.setUserId(READER);
        existing.setRating(2);
        existing.setComment("meh");
        when(reviews.findByRecipeGroupIdAndUserId(9L, READER)).thenReturn(Optional.of(existing));

        service.saveMine(10L, READER, 5, "   ");

        verify(reviews).save(existing);
        assertThat(existing.getRating()).isEqualTo(5);
        assertThat(existing.getComment()).isNull();
    }

    @Test
    void aReviewSentTwiceAtOnceIsStoredOnce() {
        RecipeReview existing = new RecipeReview();
        existing.setId("r1");
        existing.setUserId(READER);
        existing.setRecipeGroupId(9L);
        when(reviews.findByRecipeGroupIdAndUserId(9L, READER)).thenReturn(Optional.empty(), Optional.of(existing));
        when(reviews.save(any())).thenThrow(new org.springframework.dao.DuplicateKeyException("dup"))
                .thenAnswer(call -> call.getArgument(0));

        service.saveMine(10L, READER, 5, "Great");

        assertThat(existing.getRating()).isEqualTo(5);
        assertThat(existing.getComment()).isEqualTo("Great");
    }

    @Test
    void ownerCannotRateTheirOwnRecipe() {
        assertThatThrownBy(() -> service.saveMine(10L, OWNER, 5, null))
                .isInstanceOf(RecipeAccessDeniedException.class);
        verify(reviews, never()).save(any());
    }

    @Test
    void ratingMustBeOneToFive() {
        assertThatThrownBy(() -> service.saveMine(10L, READER, 0, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.saveMine(10L, READER, 6, null)).isInstanceOf(IllegalArgumentException.class);
        verify(reviews, never()).save(any());
    }

    @Test
    void privateRecipeCannotBeReviewedOrReadByOthers() {
        recipe.setVisibility(Visibility.PRIVATE);
        assertThatThrownBy(() -> service.saveMine(10L, READER, 3, null))
                .isInstanceOf(RecipeAccessDeniedException.class);
        assertThatThrownBy(() -> service.summary(10L, READER)).isInstanceOf(RecipeAccessDeniedException.class);
    }

    @Test
    void summaryRoundsTheAverageAndShortensAuthorNames() {
        RecipeReview mine = review("r1", READER, 5, "Great");
        RecipeReview other = review("r2", 3L, 4, null);
        when(reviews.ratingStats(9L)).thenReturn(List.of(new RatingStats(4.4666, 3)));
        when(reviews.findTop50ByRecipeGroupIdOrderByUpdatedAtDesc(9L)).thenReturn(List.of(mine, other));
        when(users.findAllById(any())).thenReturn(List.of(user(READER, "Priya Sharma"), user(3L, "Sam")));

        Summary summary = service.summary(10L, READER);

        assertThat(summary.average()).isEqualTo(4.5);
        assertThat(summary.count()).isEqualTo(3);
        assertThat(summary.canReview()).isTrue();
        assertThat(summary.mine()).isNotNull();
        assertThat(summary.mine().authorName()).isEqualTo("Priya S.");
        assertThat(summary.reviews()).extracting(RecipeReviewDtos.ReviewView::authorName)
                .containsExactly("Priya S.", "Sam");
        assertThat(summary.reviews().get(1).mine()).isFalse();
    }

    @Test
    void signedOutAndOwnerCannotReview() {
        assertThat(service.summary(10L, null).canReview()).isFalse();
        assertThat(service.summary(10L, OWNER).canReview()).isFalse();
    }

    @Test
    void onlyTheOwnerDeletesOthersReviewsAndOnlyOnTheirRecipe() {
        RecipeReview onThisRecipe = review("r1", READER, 1, "rude");
        RecipeReview elsewhere = review("r2", READER, 1, "rude");
        elsewhere.setRecipeGroupId(99L);
        when(reviews.findById("r1")).thenReturn(Optional.of(onThisRecipe));
        when(reviews.findById("r2")).thenReturn(Optional.of(elsewhere));

        assertThatThrownBy(() -> service.deleteReview(10L, "r1", READER))
                .isInstanceOf(RecipeAccessDeniedException.class);
        assertThatThrownBy(() -> service.deleteReview(10L, "r2", OWNER))
                .isInstanceOf(NoSuchElementException.class);

        service.deleteReview(10L, "r1", OWNER);
        verify(reviews).delete(onThisRecipe);
    }

    @Test
    void deletedAccountErasesItsReviews() {
        service.onUserDeleted(new UserDeletedEvent(READER));
        verify(reviews).deleteByUserId(READER);
    }

    private static RecipeReview review(String id, long userId, int rating, String comment) {
        RecipeReview review = new RecipeReview();
        review.setId(id);
        review.setRecipeGroupId(9L);
        review.setUserId(userId);
        review.setRating(rating);
        review.setComment(comment);
        return review;
    }

    private static User user(long id, String name) {
        User user = new User();
        user.setId(id);
        user.setName(name);
        return user;
    }
}
