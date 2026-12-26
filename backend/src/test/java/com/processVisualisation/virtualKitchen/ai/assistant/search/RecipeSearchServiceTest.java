package com.processVisualisation.virtualKitchen.ai.assistant.search;

import com.processVisualisation.virtualKitchen.ai.assistant.AssistantReplyException;
import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeCatalogDigestService;
import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeCatalogDigestService.Candidate;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.HealthProfileService;
import com.processVisualisation.virtualKitchen.ai.platform.config.AiGenerationParamsProperties;
import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestOutcome;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestQueueService;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiWork;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiJsonResponseSupport;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiResponseService;
import com.processVisualisation.virtualKitchen.ai.platform.routing.FallbackReason;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionOutcome;
import com.processVisualisation.virtualKitchen.ai.provider.AiClient;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiRequest;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** {@link RecipeSearchService} with a scripted model behind a pass-through queue. */
class RecipeSearchServiceTest {

    private static final Long USER = 7L;

    private final Deque<String> scripted = new ArrayDeque<>();
    private final List<AiRequest> requests = new ArrayList<>();
    private final RecipeCatalogDigestService catalog = mock(RecipeCatalogDigestService.class);
    private final AiRequestQueueService queue = mock(AiRequestQueueService.class);
    private RecipeSearchService service;

    @BeforeEach
    void setUp() throws Exception {
        ModelDefinition model = new ModelDefinition();
        model.setKey("gemini-flash");
        model.setTier(ModelTier.PAID);
        model.setProviderModelId("gemini-test");
        ModelSelectionOutcome selection = new ModelSelectionOutcome(model, false, FallbackReason.NONE, null);
        when(queue.executeBounded(eq(USER), any(), any(), eq("r1"), eq(RecipeSearchService.CONTEXT), any(), any(AiWork.class)))
                .thenAnswer(invocation -> {
                    AiWork<Object> work = invocation.getArgument(6);
                    return AiRequestOutcome.fresh("job-1", work.run(selection), selection, null);
                });
        AiClient client = request -> {
            requests.add(request);
            return AiResponse.builder().content(scripted.poll()).build();
        };
        AiClientResolver resolver = mock(AiClientResolver.class);
        when(resolver.resolveTextClient(model)).thenReturn(client);
        HealthProfileService profiles = mock(HealthProfileService.class);
        when(profiles.forAi(USER)).thenReturn(Optional.empty());
        service = new RecipeSearchService(catalog, profiles, queue, resolver,
                new AiJsonResponseSupport(mock(AiResponseService.class)), new AiGenerationParamsProperties());
    }

    @Test
    void returnsTheRecipesInTheModelsOrder_withoutInventedOrRepeatedOnes() {
        recipes(3);
        scripted.add("""
                {"summary":"Two light dinners.","matches":[{"recipeId":2,"reason":"Only 300 kcal"},
                 {"recipeId":99,"reason":"made up"},{"recipeId":2,"reason":"again"},{"recipeId":1,"reason":" "}]}""");

        RecipeSearchService.Result result = service.search(USER, "light dinner", "r1");

        assertThat(result.summary()).isEqualTo("Two light dinners.");
        assertThat(result.matches()).extracting(RecipeSearchService.Match::recipeId).containsExactly(2L, 1L);
        assertThat(result.matches().get(0).reason()).isEqualTo("Only 300 kcal");
        assertThat(result.matches().get(1).reason()).isNull();
        assertThat(requests).singleElement().satisfies(request ->
                assertThat(request.getUserPrompt()).contains("#1 | Recipe 1").contains("light dinner").contains("Not shared."));
    }

    @Test
    void oneCallGivesAtMostFifteen() {
        recipes(20);
        scripted.add("{\"summary\":\"Many.\",\"matches\":[" + LongStream.rangeClosed(1, 20)
                .mapToObj(id -> "{\"recipeId\":" + id + ",\"reason\":\"fits\"}").collect(Collectors.joining(",")) + "]}");

        assertThat(service.search(USER, "dinner", "r1").matches()).hasSize(RecipeSearchService.MAX_RESULTS);
        assertThat(requests).hasSize(1);
    }

    @Test
    void nothingThatFits_isAnAnswer() {
        recipes(1);
        scripted.add("{\"summary\":\"A nut-free cake would fit.\",\"matches\":[]}");

        RecipeSearchService.Result result = service.search(USER, "nut-free cake", "r1");

        assertThat(result.matches()).isEmpty();
        assertThat(result.summary()).isEqualTo("A nut-free cake would fit.");
        assertThat(requests).hasSize(1);
    }

    @Test
    void anUnreadableAnswer_isAskedForOnceMore() {
        recipes(1);
        scripted.add("sorry");
        scripted.add("{\"summary\":\"One.\",\"matches\":[{\"recipeId\":1,\"reason\":\"fits\"}]}");
        assertThat(service.search(USER, "dinner", "r1").matches()).hasSize(1);
        assertThat(requests).extracting(AiRequest::getOperation).containsExactly("RECIPE_SEARCH", "RECIPE_SEARCH_RETRY");

        scripted.add("sorry");
        scripted.add("{\"summary\":\"no list\"}");
        assertThatThrownBy(() -> service.search(USER, "dinner", "r1")).isInstanceOf(AssistantReplyException.class);
    }

    @Test
    void withoutAQuestionOrRecipes_noCallIsMade() {
        assertThatThrownBy(() -> service.search(USER, "  ", "r1")).isInstanceOf(IllegalArgumentException.class);
        recipes(0);
        assertThat(service.search(USER, "dinner", "r1").matches()).isEmpty();
        verifyNoInteractions(queue);
    }

    private void recipes(int count) {
        Map<Long, Candidate> candidates = new LinkedHashMap<>();
        for (long id = 1; id <= count; id++) candidates.put(id, new Candidate(id, "Recipe " + id, id == 1, null, null, false, List.of(), 3));
        String text = candidates.values().stream().map(c -> "#" + c.id() + " | " + c.name()).collect(Collectors.joining("\n"));
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest(text, candidates, count));
    }
}
