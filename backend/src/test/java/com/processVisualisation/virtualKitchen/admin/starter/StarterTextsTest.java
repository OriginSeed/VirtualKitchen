package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.DishSuggestionService.Dish;
import com.processVisualisation.virtualKitchen.ai.assistant.AssistantReplyException;
import com.processVisualisation.virtualKitchen.ai.assistant.RecipeCreatorPromptBuilder;
import com.processVisualisation.virtualKitchen.ai.assistant.RecipeDraftWriter;
import com.processVisualisation.virtualKitchen.ai.platform.config.AiGenerationParamsProperties;
import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestOutcome;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestQueueService;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiWork;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The two texts AI writes for a run, the dish list and a recipe, with a scripted model behind a pass-through queue. */
class StarterTextsTest {

    private static final Long USER = 7L;

    private final Deque<String> scripted = new ArrayDeque<>();
    private final List<AiRequest> requests = new ArrayList<>();
    private final PublicRecipeNames publicNames = mock(PublicRecipeNames.class);
    private DishSuggestionService dishes;
    private RecipeDraftWriter drafts;

    @BeforeEach
    void setUp() throws Exception {
        ModelDefinition model = new ModelDefinition();
        model.setKey("text");
        model.setProviderModelId("text-test");
        ModelSelectionOutcome selection = new ModelSelectionOutcome(model, false, FallbackReason.NONE, null);
        AiRequestQueueService queue = mock(AiRequestQueueService.class);
        when(queue.executeBounded(eq(USER), any(), any(), any(), any(), any(), any(AiWork.class))).thenAnswer(invocation -> {
            AiWork<Object> work = invocation.getArgument(6);
            return AiRequestOutcome.fresh("job-1", work.run(selection), selection, null);
        });
        AiClient client = request -> {
            requests.add(request);
            return AiResponse.builder().content(scripted.poll()).build();
        };
        AiClientResolver resolver = mock(AiClientResolver.class);
        when(resolver.resolveTextClient(model)).thenReturn(client);
        AiJsonResponseSupport responses = new AiJsonResponseSupport(mock(AiResponseService.class));
        dishes = new DishSuggestionService(publicNames, queue, resolver, responses, new AiGenerationParamsProperties());
        drafts = new RecipeDraftWriter(new RecipeCreatorPromptBuilder(), queue, resolver, responses, new AiGenerationParamsProperties());
    }

    @Test
    void dishesComeGroupedByRegion_eachOnce_andOnlyForTheRegionsAskedFor() {
        when(publicNames.all()).thenReturn(List.of("Dal makhani"));
        scripted.add(list("kerala", "Avial", "Punjab", "Dal-Makhani", "Goa", "Xacuti", "Punjab", "Sarson ka Saag", "Kerala", "avial",
                "Kerala", "Puttu", "Kerala", "Appam"));

        List<Dish> found = dishes.find(USER, "India", List.of("Punjab", "Kerala"), 2, "no fish", "r1");

        assertThat(found).extracting(Dish::region, Dish::name, Dish::alreadyPublic).containsExactly(
                tuple("Punjab", "Dal-Makhani", true), tuple("Punjab", "Sarson ka Saag", false),
                tuple("Kerala", "Avial", false), tuple("Kerala", "Puttu", false));
        assertThat(requests).singleElement().satisfies(request -> assertThat(request.getUserPrompt())
                .contains("Country: India", "region \"Punjab\": 2", "region \"Kerala\": 2", "no fish", "Dal makhani"));
    }

    @Test
    void tooFewDishes_theMissingOnesAreAskedForOnce() {
        scripted.add(list("Italy", "Lasagne", "Italy", "Risotto"));
        scripted.add(list("Italy", "risotto", "Italy", "Tiramisu"));

        List<Dish> found = dishes.find(USER, "Italy", List.of(), 4, null, "r1");

        assertThat(found).extracting(Dish::name).containsExactly("Lasagne", "Risotto", "Tiramisu");
        assertThat(found).extracting(Dish::region).containsOnlyNulls();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(1).getUserPrompt()).contains("region \"Italy\": 2", "Already chosen\nLasagne, Risotto");
    }

    @Test
    void anUnreadableDishList_isAskedForAgain_andThenFails() {
        scripted.add("sorry");
        scripted.add(list("Italy", "Lasagne"));
        assertThat(dishes.find(USER, "Italy", List.of(), 1, null, "r1")).hasSize(1);

        scripted.add("sorry");
        scripted.add("{\"dishes\":[]}");
        assertThatThrownBy(() -> dishes.find(USER, "Italy", List.of(), 1, null, "r1")).isInstanceOf(AssistantReplyException.class);
    }

    @Test
    void aHundredDishesGetRoomForALongAnswer() {
        scripted.add(list("Italy", "Lasagne"));
        dishes.find(USER, "Italy", List.of(), 100, null, "r1");
        assertThat(requests.get(0).getMaxTokens()).isEqualTo(12_000);
    }

    @Test
    void namesAreComparedWithoutCaseAccentsAndPunctuation() {
        assertThat(PublicRecipeNames.key(" Crème  Brûlée ")).isEqualTo(PublicRecipeNames.key("creme-brulee"));
        assertThat(PublicRecipeNames.key("दाल मखनी")).isNotEqualTo(PublicRecipeNames.key("दल मखन"));
        assertThat(PublicRecipeNames.key(null)).isEmpty();
    }

    @Test
    void aRecipeIsWrittenWithoutTheAdminsHealthProfile() {
        scripted.add(recipe());

        var draft = drafts.write(USER, "Write the whole recipe for Avial.", "r1", "dish-1");

        assertThat(draft.title()).isEqualTo("Avial");
        assertThat(draft.ingredients()).hasSize(1);
        assertThat(requests).singleElement().satisfies(request ->
                assertThat(request.getUserPrompt()).contains("Not shared.", "Write the whole recipe for Avial."));
    }

    @Test
    void ideasInsteadOfARecipe_areAskedForAgain() {
        scripted.add("""
                {"reply":"Some ideas","offTopic":false,"ideas":[{"title":"Avial","summary":"","whyItFits":"","source":"CLASSIC","recipeId":0}],
                 "draft":[],"followUps":[]}""");
        scripted.add(recipe());
        assertThat(drafts.write(USER, "Avial", "r1", "dish-1").title()).isEqualTo("Avial");
        assertThat(requests.get(1).getUserPrompt()).contains("\"draft\" must hold the whole recipe");

        scripted.add("sorry");
        scripted.add("sorry");
        assertThatThrownBy(() -> drafts.write(USER, "Avial", "r1", "dish-1")).isInstanceOf(AssistantReplyException.class);
    }

    private static String recipe() {
        return """
                {"reply":"Here it is","offTopic":false,"ideas":[],"draft":[{"title":"Avial","description":"Vegetables in coconut.",
                 "servings":4,"totalMinutes":40,"ingredients":[{"name":"coconut","quantity":"1","unit":"cup","note":""}],
                 "steps":["Grind the coconut.","Cook the vegetables."],"tips":[]}],"followUps":[]}""";
    }

    /** A dish list from region, name, region, name, … */
    private static String list(String... regionsAndNames) {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < regionsAndNames.length; i += 2) {
            items.add("{\"region\":\"" + regionsAndNames[i] + "\",\"name\":\"" + regionsAndNames[i + 1] + "\",\"description\":\"A dish.\"}");
        }
        return "{\"dishes\":[" + String.join(",", items) + "]}";
    }

    private static org.assertj.core.groups.Tuple tuple(Object... values) {
        return org.assertj.core.groups.Tuple.tuple(values);
    }
}
