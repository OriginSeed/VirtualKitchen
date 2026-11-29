package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeCatalogDigestService;
import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeChatContextService;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantScope;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThreadRepository;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.HealthProfileService;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.UserHealthProfile;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.UserHealthProfileRepository;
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
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** {@link AssistantService} with a scripted model behind a pass-through queue and in-memory threads. */
class AssistantServiceTest {

    private static final Long USER = 7L;
    private static final Long OTHER = 8L;

    private final Deque<String> scripted = new ArrayDeque<>();
    private final List<AiRequest> requests = new ArrayList<>();
    private final Map<String, AssistantThread> store = new HashMap<>();
    private final Map<Long, RecipeTemplate> recipes = new HashMap<>();
    private UserHealthProfile profile;
    private RecipeCatalogDigestService catalog;
    private AssistantService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        ModelDefinition model = new ModelDefinition();
        model.setKey("gemini-flash");
        model.setTier(ModelTier.PAID);
        model.setProviderModelId("gemini-test");
        ModelSelectionOutcome selection = new ModelSelectionOutcome(model, false, FallbackReason.NONE, null);

        AiRequestQueueService queue = mock(AiRequestQueueService.class);
        when(queue.executeBounded(eq(USER), any(), any(), any(), eq(AssistantService.CONTEXT), any(), any(AiWork.class)))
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

        AssistantThreadRepository threads = mock(AssistantThreadRepository.class);
        when(threads.findByUserIdAndScopeAndRecipeId(any(), any(), any())).thenAnswer(inv ->
                Optional.ofNullable(store.get(key(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)))));
        when(threads.save(any(AssistantThread.class))).thenAnswer(inv -> {
            AssistantThread t = inv.getArgument(0);
            store.put(key(t.getUserId(), t.getScope(), t.getRecipeId()), t);
            return t;
        });

        RecipeTemplateRepository recipeRepository = mock(RecipeTemplateRepository.class);
        when(recipeRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(recipes.get((Long) inv.getArgument(0))));

        UserHealthProfileRepository profiles = mock(UserHealthProfileRepository.class);
        when(profiles.findById(USER)).thenAnswer(inv -> Optional.ofNullable(profile));

        RecipeChatContextService recipeContext = mock(RecipeChatContextService.class);
        when(recipeContext.describe(any())).thenAnswer(inv -> "Name: " + ((RecipeTemplate) inv.getArgument(0)).getName());

        catalog = mock(RecipeCatalogDigestService.class);

        service = new AssistantService(threads, recipeRepository, new HealthProfileService(profiles), recipeContext,
                catalog, new AssistantPromptBuilder(), queue, resolver,
                new AiJsonResponseSupport(mock(AiResponseService.class)));

        recipes.put(1L, recipe(1L, "Dal tadka", USER, Visibility.PRIVATE));
        recipes.put(2L, recipe(2L, "Secret curry", OTHER, Visibility.PRIVATE));
    }

    @Test
    void recipeReply_keepsSuggestions_andSavesBothMessages() {
        scripted.add("""
                {"reply":"Two easy wins.","suggestions":[
                  {"title":"Halve the salt (2 tsp -> 1 tsp)","kind":"reduce","rationale":"Less sodium.","impact":"-40% sodium"},
                  {"title":"","kind":"ADD","rationale":"x","impact":""},
                  {"title":"Use mustard oil sparingly","kind":"WEIRD","rationale":"","impact":""}],
                 "recipeRefs":[{"recipeId":2,"reason":"x"}],"followUps":["What about ghee?"]}""");

        AssistantService.Exchange exchange = service.send(USER, AssistantScope.RECIPE, 1L, "Make it heart healthy",
                List.of("Low sodium", " Low sodium "), "m1");

        assertThat(exchange.reply().getSuggestions()).extracting(AssistantThread.Suggestion::id, AssistantThread.Suggestion::kind)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("s1", "REDUCE"), org.assertj.core.groups.Tuple.tuple("s2", "OTHER"));
        assertThat(exchange.reply().getRecipeRefs()).isEmpty();
        assertThat(exchange.reply().getFollowUps()).containsExactly("What about ghee?");
        assertThat(exchange.userMessage().getContext()).containsExactly("Low sodium");
        AssistantThread saved = store.get(key(USER, AssistantScope.RECIPE, 1L));
        assertThat(saved.getMessages()).extracting(AssistantThread.Message::getRole)
                .containsExactly(AssistantThread.Role.USER, AssistantThread.Role.ASSISTANT);
        assertThat(requests).singleElement().satisfies(r -> {
            assertThat(r.getResponseSchemaName()).isEqualTo(AssistantReplyOutput.SCHEMA_NAME);
            assertThat(r.getUserPrompt()).contains("Name: Dal tadka").contains("- Low sodium").contains("Make it heart healthy");
        });
    }

    @Test
    void globalReply_dropsInventedRecipes_andSuggestions() {
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest("#1 | Dal tadka | mine",
                Map.of(1L, new RecipeCatalogDigestService.Candidate(1L, "Dal tadka", true, null, null, List.of(), 3)), 1));
        scripted.add("""
                {"reply":"Try these.","suggestions":[{"title":"x","kind":"ADD","rationale":"","impact":""}],
                 "recipeRefs":[{"recipeId":1,"reason":"High protein"},{"recipeId":99,"reason":"made up"},{"recipeId":1,"reason":"dup"}],
                 "followUps":[]}""");

        AssistantService.Exchange exchange = service.send(USER, AssistantScope.GLOBAL, null, "High protein ideas", null, "m2");

        assertThat(exchange.reply().getSuggestions()).isEmpty();
        assertThat(exchange.reply().getRecipeRefs()).singleElement().satisfies(ref -> {
            assertThat(ref.recipeId()).isEqualTo(1L);
            assertThat(ref.name()).isEqualTo("Dal tadka");
            assertThat(ref.mine()).isTrue();
        });
    }

    @Test
    void healthProfile_isSentOnlyWhileSwitchedOn() {
        profile = new UserHealthProfile();
        profile.setUserId(USER);
        profile.setAllergies(List.of("peanuts"));
        profile.setConditions(List.of("hypertension"));
        scripted.add("{\"reply\":\"ok\",\"suggestions\":[],\"recipeRefs\":[],\"followUps\":[]}");
        service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "m3");
        assertThat(requests.get(0).getUserPrompt()).contains("Allergies / must avoid: peanuts").contains("hypertension");

        profile.setUseInAi(false);
        scripted.add("{\"reply\":\"ok\",\"suggestions\":[],\"recipeRefs\":[],\"followUps\":[]}");
        service.send(USER, AssistantScope.RECIPE, 1L, "hi again", null, "m4");
        assertThat(requests.get(1).getUserPrompt()).doesNotContain("peanuts").contains("Not shared.");
    }

    @Test
    void earlierTurns_areFoldedIntoThePrompt() {
        scripted.add("{\"reply\":\"Lower the salt.\",\"suggestions\":[{\"title\":\"Halve the salt\",\"kind\":\"REDUCE\",\"rationale\":\"\",\"impact\":\"\"}],\"recipeRefs\":[],\"followUps\":[]}");
        service.send(USER, AssistantScope.RECIPE, 1L, "Less sodium please", null, "m5");
        scripted.add("{\"reply\":\"Sure.\",\"suggestions\":[],\"recipeRefs\":[],\"followUps\":[]}");
        service.send(USER, AssistantScope.RECIPE, 1L, "And less oil?", null, "m6");

        assertThat(requests.get(1).getUserPrompt())
                .contains("User: Less sodium please")
                .contains("Assistant: Lower the salt. [suggested: Halve the salt]")
                .contains("## New message from the user\nAnd less oil?");
    }

    @Test
    void invalidAnswer_isRetriedOnce_thenFails() {
        scripted.add("not json");
        scripted.add("{\"reply\":\"Fixed.\",\"suggestions\":[],\"recipeRefs\":[],\"followUps\":[]}");
        assertThat(service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "m7").reply().getText()).isEqualTo("Fixed.");
        assertThat(requests.get(1).getUserPrompt()).contains("Your previous answer could not be used");

        scripted.add("{\"reply\":\"\"}");
        scripted.add("{\"reply\":\"  \"}");
        assertThatThrownBy(() -> service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "m8"))
                .isInstanceOf(AssistantReplyException.class);
        assertThat(store.get(key(USER, AssistantScope.RECIPE, 1L)).getMessages()).hasSize(2);
    }

    @Test
    void someoneElsesPrivateRecipe_isRefused() {
        assertThatThrownBy(() -> service.send(USER, AssistantScope.RECIPE, 2L, "hi", null, "m9"))
                .isInstanceOf(RecipeAccessDeniedException.class);
        assertThatThrownBy(() -> service.thread(USER, AssistantScope.RECIPE, 2L))
                .isInstanceOf(RecipeAccessDeniedException.class);
        assertThat(requests).isEmpty();
    }

    @Test
    void markApplied_recordsKnownSuggestionsAndVersion() {
        scripted.add("{\"reply\":\"r\",\"suggestions\":[{\"title\":\"A\",\"kind\":\"ADD\",\"rationale\":\"\",\"impact\":\"\"},{\"title\":\"B\",\"kind\":\"ADD\",\"rationale\":\"\",\"impact\":\"\"}],\"recipeRefs\":[],\"followUps\":[]}");
        AssistantThread.Message reply = service.send(USER, AssistantScope.RECIPE, 1L, "improve", null, "m10").reply();
        RecipeTemplate v2 = recipe(3L, "Dal tadka", USER, Visibility.PRIVATE);
        v2.setVersionNumber(2);
        recipes.put(3L, v2);

        AssistantThread.Message marked = service.markApplied(USER, 1L, reply.getId(), List.of("s2", "s9"), 3L);

        assertThat(marked.getApplied().suggestionIds()).containsExactly("s2");
        assertThat(marked.getApplied().versionNumber()).isEqualTo(2);
        assertThatThrownBy(() -> service.markApplied(USER, 1L, reply.getId(), List.of("s9"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void threadKeepsOnlyTheLatestMessages() {
        AssistantThread thread = new AssistantThread();
        for (int i = 0; i < AssistantThread.MAX_MESSAGES + 4; i++) {
            AssistantThread.Message m = new AssistantThread.Message();
            m.setText("m" + i);
            thread.append(m);
        }
        assertThat(thread.getMessages()).hasSize(AssistantThread.MAX_MESSAGES);
        assertThat(thread.getMessages().get(0).getText()).isEqualTo("m4");
    }

    private static RecipeTemplate recipe(Long id, String name, Long owner, Visibility visibility) {
        RecipeTemplate r = new RecipeTemplate();
        r.setId(id);
        r.setName(name);
        r.setCreatedBy(owner);
        r.setVisibility(visibility);
        return r;
    }

    private static String key(Object user, Object scope, Object recipe) {
        return user + "|" + scope + "|" + recipe;
    }
}
