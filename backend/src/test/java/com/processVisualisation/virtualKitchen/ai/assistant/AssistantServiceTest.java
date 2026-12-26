package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeCatalogDigestService;
import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeChatContextService;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantScope;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThreadRepository;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThreadStore;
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

    private InMemoryThreadStore threadStore;

    /** Keeps the threads in {@link #store}, as the database does. */
    private class InMemoryThreadStore extends AssistantThreadStore {
        private boolean broken;

        InMemoryThreadStore() {
            super(null);
        }

        @Override
        public void append(AssistantThread thread, java.time.Instant now, AssistantThread.Message... added) {
            if (broken) throw new IllegalStateException("database away");
            AssistantThread saved = store.computeIfAbsent(
                    key(thread.getUserId(), thread.getScope(), thread.getRecipeId(), thread.getConversationId()), k -> thread);
            saved.setId("thread-1");
            saved.getMessages().addAll(List.of(added));
        }

        @Override
        public boolean markApplied(String threadId, String messageId, AssistantThread.Applied applied, java.time.Instant now) {
            return true;
        }
    }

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
        when(threads.findByUserIdAndScopeAndRecipeIdAndConversationId(any(), any(), any(), any())).thenAnswer(inv ->
                Optional.ofNullable(store.get(key(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2), inv.getArgument(3)))));
        threadStore = new InMemoryThreadStore();

        RecipeTemplateRepository recipeRepository = mock(RecipeTemplateRepository.class);
        when(recipeRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(recipes.get((Long) inv.getArgument(0))));

        UserHealthProfileRepository profiles = mock(UserHealthProfileRepository.class);
        when(profiles.findById(USER)).thenAnswer(inv -> Optional.ofNullable(profile));

        RecipeChatContextService recipeContext = mock(RecipeChatContextService.class);
        when(recipeContext.describe(any())).thenAnswer(inv -> "Name: " + ((RecipeTemplate) inv.getArgument(0)).getName());

        catalog = mock(RecipeCatalogDigestService.class);

        service = new AssistantService(threads, threadStore, recipeRepository, new HealthProfileService(profiles), recipeContext,
                catalog, new AssistantPromptBuilder(), new RecipeCreatorPromptBuilder(), queue, resolver,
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
                Map.of(1L, new RecipeCatalogDigestService.Candidate(1L, "Dal tadka", true, null, null, false, List.of(), 3)), 1));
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
    void sendingAMessageAgain_returnsItsStoredAnswer() {
        scripted.add("{\"reply\":\"Less salt.\",\"suggestions\":[],\"recipeRefs\":[],\"followUps\":[]}");
        AssistantService.Exchange first = service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "same");

        AssistantService.Exchange again = service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "same");

        assertThat(again).isEqualTo(first);
        assertThat(requests).hasSize(1);
    }

    @Test
    void aMessageThatFailed_canBeSentAgain() {
        scripted.add("not json");
        scripted.add("not json");
        assertThatThrownBy(() -> service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "same"))
                .isInstanceOf(AssistantReplyException.class);
        scripted.add("{\"reply\":\"Now it works.\",\"suggestions\":[],\"recipeRefs\":[],\"followUps\":[]}");

        assertThat(service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "same").reply().getText()).isEqualTo("Now it works.");
    }

    @Test
    void anAnswerIsShown_evenWhenTheConversationCannotBeSaved() {
        threadStore.broken = true;
        scripted.add("{\"reply\":\"Less salt.\",\"suggestions\":[],\"recipeRefs\":[],\"followUps\":[]}");

        assertThat(service.send(USER, AssistantScope.RECIPE, 1L, "hi", null, "m1").reply().getText()).isEqualTo("Less salt.");
    }

    @Test
    void newRecipesWrittenAtTheSameTime_haveTheirOwnConversations() {
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest("", Map.of(), 0));
        String reply = "{\"reply\":\"Here.\",\"offTopic\":false,\"ideas\":[],\"draft\":[],\"followUps\":[]}";
        scripted.add(reply);
        service.send(USER, AssistantScope.CREATE, null, "tab-1", "Tomato soup", null, null, "a");
        scripted.add(reply);
        service.send(USER, AssistantScope.CREATE, null, "tab-2", "Chicken biryani", null, null, "b");

        assertThat(requests.get(1).getUserPrompt()).contains("Chicken biryani").doesNotContain("Tomato soup");
        assertThat(service.thread(USER, AssistantScope.CREATE, null, "tab-1").getMessages()).hasSize(2);
        assertThat(service.thread(USER, AssistantScope.CREATE, null, "tab-3").getMessages()).isEmpty();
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

    private static final String DRAFT_JSON = """
            {"title":"Hyderabadi chicken biryani","description":"Mild, layered dum biryani.","servings":4,"totalMinutes":75,
             "ingredients":[{"name":"basmati rice","quantity":"2","unit":"cup","note":"soaked 30 min"},
                            {"name":"chicken","quantity":"500","unit":"g","note":""}],
             "steps":["Marinate the chicken in curd and spices for 30 minutes.","Parboil the rice.","Layer and cook on dum for 25 minutes."],
             "tips":["Rest 10 minutes before serving."]}""";

    @Test
    void creatorIdeas_keepOnlyListedRecipesAsExisting_andSendPreferences() {
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest("#1 | Dal tadka | mine",
                Map.of(1L, new RecipeCatalogDigestService.Candidate(1L, "Dal tadka", true, null, null, false, List.of(), 3)), 1));
        scripted.add("""
                {"reply":"Three cosy ideas.","offTopic":false,"draft":[],"followUps":["Make the first one"],
                 "ideas":[{"title":"Dal tadka","summary":"Lentils.","whyItFits":"Warm.","source":"EXISTING","recipeId":1},
                          {"title":"Tomato soup","summary":"Soup.","whyItFits":"Rainy day.","source":"EXISTING","recipeId":99},
                          {"title":"Masala khichdi","summary":"One pot.","whyItFits":"Quick.","source":"new","recipeId":0}]}""");

        CreatorPreferences prefs = new CreatorPreferences("Dinner", "Rainy day", "Indian", 30, 2, null,
                List.of("Vegetarian"), List.of("rice", "lentils"));
        AssistantService.Exchange exchange = service.send(USER, AssistantScope.CREATE, null, "Something comforting",
                null, prefs, "c1");

        assertThat(exchange.reply().getIdeas()).extracting(AssistantThread.RecipeIdea::source, AssistantThread.RecipeIdea::recipeId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("EXISTING", 1L),
                        org.assertj.core.groups.Tuple.tuple("CLASSIC", null),
                        org.assertj.core.groups.Tuple.tuple("NEW", null));
        assertThat(exchange.reply().getDraft()).isNull();
        assertThat(exchange.userMessage().getContext()).contains("Meal: Dinner", "Mood: Rainy day", "Have: rice, lentils");
        assertThat(store.get(key(USER, AssistantScope.CREATE, null)).getMessages()).hasSize(2);
        assertThat(requests).singleElement().satisfies(r -> {
            assertThat(r.getResponseSchemaName()).isEqualTo(RecipeCreatorReplyOutput.SCHEMA_NAME);
            assertThat(r.getOperation()).isEqualTo("RECIPE_CREATOR_CHAT");
            assertThat(r.getSystemPrompt()).contains("recipe creator");
            assertThat(r.getUserPrompt()).contains("- Time: up to 30 min").contains("#1 | Dal tadka").contains("Something comforting");
        });
    }

    @Test
    void creatorDraft_isShownAsTheCurrentDraftWhenRefining() {
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest("", Map.of(), 0));
        scripted.add("{\"reply\":\"Here it is.\",\"offTopic\":false,\"ideas\":[],\"followUps\":[],\"draft\":[" + DRAFT_JSON + "]}");
        AssistantThread.Message first = service.send(USER, AssistantScope.CREATE, null, "Hyderabadi biryani please", null, null, "c2").reply();
        assertThat(first.getDraft().title()).isEqualTo("Hyderabadi chicken biryani");
        assertThat(first.getDraft().ingredients()).hasSize(2);

        scripted.add("{\"reply\":\"Sure, chilli halved.\",\"offTopic\":false,\"ideas\":[],\"draft\":[],\"followUps\":[]}");
        service.send(USER, AssistantScope.CREATE, null, "Less spicy", null, null, "c3");

        assertThat(requests.get(1).getUserPrompt())
                .contains("## Current draft: Hyderabadi chicken biryani")
                .contains("- 2 cup basmati rice (soaked 30 min)")
                .contains("1. Marinate the chicken")
                .contains("Assistant: Here it is. [draft: Hyderabadi chicken biryani]");
    }

    @Test
    void creatorOffTopic_dropsIdeasAndDraft() {
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest("", Map.of(), 0));
        scripted.add("{\"reply\":\"I can only help with recipes and cooking.\",\"offTopic\":true,"
                + "\"ideas\":[{\"title\":\"x\",\"summary\":\"\",\"whyItFits\":\"\",\"source\":\"NEW\",\"recipeId\":0}],"
                + "\"draft\":[" + DRAFT_JSON + "],\"followUps\":[]}");

        AssistantThread.Message reply = service.send(USER, AssistantScope.CREATE, null, "Who won the match?", null, null, "c4").reply();

        assertThat(reply.isOffTopic()).isTrue();
        assertThat(reply.getIdeas()).isEmpty();
        assertThat(reply.getDraft()).isNull();
    }

    @Test
    void creatorDraftWithoutSteps_isRetried() {
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest("", Map.of(), 0));
        scripted.add("{\"reply\":\"Here.\",\"offTopic\":false,\"ideas\":[],\"followUps\":[],\"draft\":[{\"title\":\"Soup\","
                + "\"description\":\"\",\"servings\":2,\"totalMinutes\":20,\"ingredients\":[{\"name\":\"tomato\",\"quantity\":\"4\",\"unit\":\"\",\"note\":\"\"}],"
                + "\"steps\":[],\"tips\":[]}]}");
        scripted.add("{\"reply\":\"Here.\",\"offTopic\":false,\"ideas\":[],\"followUps\":[],\"draft\":[" + DRAFT_JSON + "]}");

        AssistantThread.Message reply = service.send(USER, AssistantScope.CREATE, null, "Soup", null, null, "c5").reply();

        assertThat(reply.getDraft()).isNotNull();
        assertThat(requests.get(1).getUserPrompt()).contains("the draft needs at least one step");
        assertThat(requests.get(1).getOperation()).isEqualTo("RECIPE_CREATOR_CHAT_RETRY");
    }

    private static final String IDEAS_JSON = """
            [{"title":"Pressure cooker dal tadka","summary":"One pot.","whyItFits":"Faster.","source":"CLASSIC","recipeId":0},
             {"title":"Slow cooker dal tadka","summary":"Hands off.","whyItFits":"Creamier.","source":"EXISTING","recipeId":42}]""";

    private static String recipeReply(String topic, String suggestions, String ideas, String draft) {
        return "{\"reply\":\"r\",\"topic\":\"" + topic + "\",\"suggestions\":" + suggestions
                + ",\"recipeRefs\":[],\"ideas\":" + ideas + ",\"draft\":" + draft + ",\"followUps\":[]}";
    }

    private static final String ONE_SUGGESTION =
            "[{\"title\":\"Halve the salt\",\"kind\":\"REDUCE\",\"rationale\":\"\",\"impact\":\"\"}]";

    @Test
    void recipeOtherWays_areIdeas_withoutLinksOrSuggestions() {
        scripted.add(recipeReply("SAME_DISH", ONE_SUGGESTION, IDEAS_JSON, "[]"));

        AssistantThread.Message reply = service.send(USER, AssistantScope.RECIPE, 1L, "Other ways to make this?", null, "r1").reply();

        assertThat(reply.getIdeas()).extracting(AssistantThread.RecipeIdea::title)
                .containsExactly("Pressure cooker dal tadka", "Slow cooker dal tadka");
        assertThat(reply.getIdeas()).allSatisfy(idea -> assertThat(idea.recipeId()).isNull());
        assertThat(reply.getSuggestions()).isEmpty();
        assertThat(reply.isDifferentDish()).isFalse();
    }

    @Test
    void recipeDraft_isSentBackForRefining_andCanBeMarkedApplied() {
        scripted.add(recipeReply("SAME_DISH", ONE_SUGGESTION, IDEAS_JSON, "[" + DRAFT_JSON + "]"));
        AssistantThread.Message reply = service.send(USER, AssistantScope.RECIPE, 1L, "In an oven", null, "r2").reply();
        assertThat(reply.getDraft().title()).isEqualTo("Hyderabadi chicken biryani");
        assertThat(reply.getIdeas()).isEmpty();
        assertThat(reply.getSuggestions()).isEmpty();

        scripted.add(recipeReply("SAME_DISH", "[]", "[]", "[]"));
        service.send(USER, AssistantScope.RECIPE, 1L, "Make that one milder", null, "r3");
        assertThat(requests.get(1).getUserPrompt())
                .contains("## Latest recipe card you gave: Hyderabadi chicken biryani")
                .contains("- 2 cup basmati rice (soaked 30 min)");

        assertThat(service.markApplied(USER, 1L, reply.getId(), List.of("draft"), null).getApplied().suggestionIds())
                .containsExactly("draft");
    }

    @Test
    void differentDish_isFlagged_andCannotBeAppliedToThisRecipe() {
        scripted.add(recipeReply("DIFFERENT_DISH", ONE_SUGGESTION, "[]", "[" + DRAFT_JSON + "]"));

        AssistantThread.Message reply = service.send(USER, AssistantScope.RECIPE, 1L, "Give me biryani", null, "r4").reply();

        assertThat(reply.isDifferentDish()).isTrue();
        assertThat(reply.getDraft()).isNotNull();
        assertThat(reply.getSuggestions()).isEmpty();
        assertThatThrownBy(() -> service.markApplied(USER, 1L, reply.getId(), List.of("draft"), null))
                .isInstanceOf(IllegalArgumentException.class);

        scripted.add(recipeReply("DIFFERENT_DISH", "[]", "[]", "[]"));
        service.send(USER, AssistantScope.RECIPE, 1L, "Less spicy", null, "r5");
        assertThat(requests.get(1).getUserPrompt()).contains("## Latest recipe card you gave (a different dish from the open recipe");
    }

    @Test
    void changedDifferentDish_staysDifferent_evenWhenTheModelSaysSameDish() {
        scripted.add(recipeReply("DIFFERENT_DISH", "[]", "[]", "[" + DRAFT_JSON + "]"));
        service.send(USER, AssistantScope.RECIPE, 1L, "Give me biryani", null, "r9");
        scripted.add(recipeReply("SAME_DISH", "[]", "[]", "["
                + DRAFT_JSON.replace("Hyderabadi chicken biryani", "Egg and Hyderabadi Chicken Biryani") + "]"));

        AssistantThread.Message changed = service.send(USER, AssistantScope.RECIPE, 1L, "Add eggs", null, "r10").reply();

        assertThat(changed.getDraft().title()).isEqualTo("Egg and Hyderabadi Chicken Biryani");
        assertThat(changed.isDifferentDish()).isTrue();

        scripted.add(recipeReply("SAME_DISH", "[]", "[]", "["
                + DRAFT_JSON.replace("Hyderabadi chicken biryani", "Pressure cooker dal tadka") + "]"));
        assertThat(service.send(USER, AssistantScope.RECIPE, 1L, "This dal in a pressure cooker", null, "r11").reply()
                .isDifferentDish()).isFalse();
    }

    @Test
    void recipeOffTopic_keepsOnlyTheReply() {
        scripted.add(recipeReply("OFF_TOPIC", ONE_SUGGESTION, IDEAS_JSON, "[" + DRAFT_JSON + "]"));

        AssistantThread.Message reply = service.send(USER, AssistantScope.RECIPE, 1L, "Who won the match?", null, "r6").reply();

        assertThat(reply.isOffTopic()).isTrue();
        assertThat(reply.getSuggestions()).isEmpty();
        assertThat(reply.getIdeas()).isEmpty();
        assertThat(reply.getDraft()).isNull();
    }

    @Test
    void recipeDraftWithoutSteps_isRetried() {
        scripted.add(recipeReply("SAME_DISH", "[]", "[]", "[{\"title\":\"Dal\",\"ingredients\":[{\"name\":\"dal\"}],\"steps\":[]}]"));
        scripted.add(recipeReply("SAME_DISH", "[]", "[]", "[" + DRAFT_JSON + "]"));

        assertThat(service.send(USER, AssistantScope.RECIPE, 1L, "In an oven", null, "r7").reply().getDraft()).isNotNull();
        assertThat(requests.get(1).getUserPrompt()).contains("the draft needs at least one step");
    }

    @Test
    void allRecipesChat_neverReturnsIdeasOrDrafts() {
        when(catalog.digest(eq(USER), anyString())).thenReturn(new RecipeCatalogDigestService.Digest("", Map.of(), 0));
        scripted.add(recipeReply("DIFFERENT_DISH", "[]", IDEAS_JSON, "[" + DRAFT_JSON + "]"));

        AssistantThread.Message reply = service.send(USER, AssistantScope.GLOBAL, null, "Dinner?", null, "r8").reply();

        assertThat(reply.getIdeas()).isEmpty();
        assertThat(reply.getDraft()).isNull();
        assertThat(reply.isDifferentDish()).isFalse();
    }

    private static RecipeTemplate recipe(Long id, String name, Long owner, Visibility visibility) {
        RecipeTemplate r = new RecipeTemplate();
        r.setId(id);
        r.setName(name);
        r.setCreatedBy(owner);
        r.setVisibility(visibility);
        return r;
    }

    private static String key(Object user, Object scope, Object recipe, Object conversation) {
        return key(user, scope, recipe) + (conversation == null ? "" : ":" + conversation);
    }

    private static String key(Object user, Object scope, Object recipe) {
        return user + "|" + scope + "|" + recipe;
    }
}
