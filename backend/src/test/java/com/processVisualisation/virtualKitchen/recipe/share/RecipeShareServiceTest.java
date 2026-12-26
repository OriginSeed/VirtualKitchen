package com.processVisualisation.virtualKitchen.recipe.share;

import com.mongodb.client.result.UpdateResult;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeVisibilityChangedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecipeShareServiceTest {

    private RecipeShareLinkRepository links;
    private RecipeTemplateRepository recipes;
    private MongoTemplate mongoTemplate;
    private RecipeShareService service;

    @BeforeEach
    void setUp() {
        links = mock(RecipeShareLinkRepository.class);
        recipes = mock(RecipeTemplateRepository.class);
        mongoTemplate = mock(MongoTemplate.class);
        service = new RecipeShareService(links, recipes, mongoTemplate,
                new ShareUrls("https://share.example/", "https://app.example", List.of()));
        when(links.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private static RecipeTemplate recipe(long id, long owner, Visibility visibility, boolean primary) {
        RecipeTemplate recipe = new RecipeTemplate();
        recipe.setId(id);
        recipe.setCreatedBy(owner);
        recipe.setVisibility(visibility);
        recipe.setVersionGroupId(1L);
        recipe.setPrimaryVersion(primary);
        return recipe;
    }

    private static RecipeShareLink link(String token, LocalDateTime revokedAt) {
        RecipeShareLink link = new RecipeShareLink();
        link.setToken(token);
        link.setVersionGroupId(1L);
        link.setRevokedAt(revokedAt);
        return link;
    }

    @Test
    void privateRecipesCantBeShared() {
        when(recipes.findById(1L)).thenReturn(Optional.of(recipe(1, 7, Visibility.PRIVATE, true)));

        assertThatThrownBy(() -> service.getOrCreate(1L, 7L)).isInstanceOf(RecipeNotPublicException.class);
        assertThatThrownBy(() -> service.getOrCreate(1L, 8L)).isInstanceOf(RecipeAccessDeniedException.class);
        verify(links, never()).save(any());
    }

    @Test
    void firstShareCreatesAnUnguessableTokenAndLaterSharesReuseIt() {
        when(recipes.findById(1L)).thenReturn(Optional.of(recipe(1, 7, Visibility.PUBLIC, true)));
        when(links.findFirstByVersionGroupIdAndRevokedAtIsNull(1L)).thenReturn(Optional.empty());

        ShareLinkDTO created = service.getOrCreate(1L, 8L);

        assertThat(created.token()).matches("[A-Za-z0-9_-]{22}");
        assertThat(created.shareUrl()).isEqualTo("https://share.example/s/r/" + created.token());
        assertThat(created.appUrl()).isEqualTo("https://app.example/r/" + created.token());

        when(links.findFirstByVersionGroupIdAndRevokedAtIsNull(1L)).thenReturn(Optional.of(link("existing", null)));
        assertThat(service.getOrCreate(1L, 9L).token()).isEqualTo("existing");
    }

    @Test
    void aTokenOpensTheMainVersionOnlyWhileActiveAndPublic() {
        RecipeTemplate draft = recipe(2, 7, Visibility.PUBLIC, false);
        RecipeTemplate main = recipe(1, 7, Visibility.PUBLIC, true);
        when(links.findByToken("ok")).thenReturn(Optional.of(link("ok", null)));
        when(links.findByToken("revoked")).thenReturn(Optional.of(link("revoked", LocalDateTime.now())));
        when(recipes.findGroup(1L)).thenReturn(List.of(draft, main));

        assertThat(service.resolve("ok").getId()).isEqualTo(1L);
        assertThatThrownBy(() -> service.resolve("revoked")).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> service.resolve("unknown")).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> service.resolve(" ")).isInstanceOf(NoSuchElementException.class);

        main.setVisibility(Visibility.PRIVATE);
        assertThatThrownBy(() -> service.resolve("ok")).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void goingPrivateRevokesTheGroupsLinks() {
        when(mongoTemplate.updateMulti(any(Query.class), any(Update.class), eq(RecipeShareLink.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));

        service.onVisibilityChanged(new RecipeVisibilityChangedEvent(1L, Visibility.PUBLIC));
        verify(mongoTemplate, never()).updateMulti(any(Query.class), any(Update.class), eq(RecipeShareLink.class));

        service.onVisibilityChanged(new RecipeVisibilityChangedEvent(1L, Visibility.PRIVATE));
        verify(mongoTemplate).updateMulti(any(Query.class), any(Update.class), eq(RecipeShareLink.class));
    }
}
