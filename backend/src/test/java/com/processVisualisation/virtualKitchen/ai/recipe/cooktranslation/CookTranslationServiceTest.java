package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import com.processVisualisation.virtualKitchen.ai.platform.config.AiGenerationParamsProperties;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.credit.UserAiCredit;
import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.ResolvedChoice;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestOutcome;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestQueueService;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiWork;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiJsonResponseSupport;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiResponseService;
import com.processVisualisation.virtualKitchen.ai.platform.routing.FallbackReason;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionOutcome;
import com.processVisualisation.virtualKitchen.ai.provider.AiClient;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiRequest;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiResponse;
import com.processVisualisation.virtualKitchen.ai.recipe.RecipeProcessAiException;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.NarrationProperties;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.NarrationScriptBuilder;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.TranslatedNarrationService;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.TranslatedNarrationService.TranslatedStep;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.dto.StepNarrationResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationInput;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationInput.IngredientTarget;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationService;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeCopiedEvent;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeDeletedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** {@link CookTranslationService} with a pretend model, queue and store. */
class CookTranslationServiceTest {

    private static final long OWNER = 7L;
    private static final long READER = 8L;
    private static final long RECIPE = 10L;
    private static final long COPY = 20L;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final InMemoryStore store = new InMemoryStore();
    private final List<AiRequest> requests = new ArrayList<>();
    /** What the model answers for a text: its id and English text to a translation (null leaves it out). */
    private BiFunction<String, String, String> model = (id, text) -> "వంట " + text.replaceAll("[^0-9 ]", "");
    private final Process process = new Process();
    private final RecipeTemplate recipe = new RecipeTemplate();
    private CookTranslationService service;
    private final TranslatedNarrationService voices = mock(TranslatedNarrationService.class);
    /** What was asked to be spoken: each step's words by its id. */
    private final Map<String, String> spoken = new LinkedHashMap<>();
    private final UserAiCredit credits = new UserAiCredit();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        recipe.setId(RECIPE);
        recipe.setCreatedBy(OWNER);
        recipe.setVisibility(Visibility.PUBLIC);
        process.setId(1L);
        process.setRecipeId(RECIPE);
        process.setName("Main process");
        process.setNodes(new ArrayList<>(List.of(
                step("fry", "Fry the onions", "Fry the onions for 5 minutes.", "Golden onions"),
                step("boil", "Boil the rice", "Now boil the rice.", ""),
                check())));

        ModelDefinition definition = new ModelDefinition();
        definition.setKey("text-model");
        definition.setTier(ModelTier.PAID);
        definition.setProviderModelId("text-model-id");
        definition.setCreditCost(1);
        ModelSelectionOutcome selection = new ModelSelectionOutcome(definition, false, FallbackReason.NONE, null);

        RecipeTemplateRepository recipes = mock(RecipeTemplateRepository.class);
        when(recipes.findById(RECIPE)).thenReturn(Optional.of(recipe));
        RecipeTemplate copy = new RecipeTemplate();
        copy.setId(COPY);
        copy.setCreatedBy(READER);
        when(recipes.findById(COPY)).thenReturn(Optional.of(copy));
        ProcessRepository processes = mock(ProcessRepository.class);
        when(processes.findByRecipeId(RECIPE)).thenReturn(List.of(process));
        when(processes.findByRecipeId(COPY)).thenAnswer(call -> List.of(copyOfProcess()));

        AiRequestQueueService queue = mock(AiRequestQueueService.class);
        when(queue.executeBounded(eq(OWNER), eq(AiCapability.TEXT_TO_TEXT), any(), any(), eq("cook-translation"), any(), any(AiWork.class)))
                .thenAnswer(call -> AiRequestOutcome.fresh("job", ((AiWork<Object>) call.getArgument(6)).run(selection), selection, null));
        AiClient client = request -> {
            requests.add(request);
            return AiResponse.builder().content(answerTo(request)).build();
        };
        AiClientResolver clients = mock(AiClientResolver.class);
        when(clients.resolveTextClient(definition)).thenReturn(client);
        PreferredModelResolver models = mock(PreferredModelResolver.class);
        when(models.resolveChoice(any(), eq(AiCapability.TEXT_TO_TEXT))).thenReturn(ResolvedChoice.direct(definition));

        CreditService creditService = mock(CreditService.class);
        when(creditService.getOrCreateAccount(any())).thenReturn(credits);
        credits.setAvailableBalance(10);
        service = new CookTranslationService(recipes, processes, collector(),
                new CookTranslator(new AiJsonResponseSupport(mock(AiResponseService.class)), new AiGenerationParamsProperties()),
                store, queue, clients, models, voices, creditService);
    }

    @Test
    void nothingMade_isMissing_andReadingItCallsNoModel() {
        CookTranslationDTO state = service.get(OWNER, RECIPE, CookLanguage.TE);

        assertThat(state.status()).isEqualTo(CookTranslationDTO.Status.MISSING);
        assertThat(state.changed()).isEqualTo(3);
        assertThat(state.canCreate()).isTrue();
        assertThat(state.credits()).isEqualTo(1);
        assertThat(state.texts()).isEmpty();
        assertThat(requests).isEmpty();
    }

    @Test
    void owner_makesEveryText_andReadersGetItForFree() {
        service.ensure(OWNER, RECIPE, CookLanguage.TE);
        int made = requests.size();

        CookTranslationDTO state = service.get(READER, RECIPE, CookLanguage.TE);

        assertThat(state.status()).isEqualTo(CookTranslationDTO.Status.READY);
        assertThat(state.canCreate()).isFalse();
        assertThat(state.texts().get("1:fry")).containsOnlyKeys("title", "spoken", "result");
        assertThat(state.texts().get("1:done")).containsOnlyKeys("question", "yes", "no", "notes");
        assertThat(state.texts()).containsKeys("name:onion", "name:a pinch").doesNotContainKey("process:1");
        assertThat(requests).hasSize(made);
        assertThat(service.get(OWNER, RECIPE, CookLanguage.HI).status()).isEqualTo(CookTranslationDTO.Status.MISSING);
    }

    @Test
    void anythingElseThanTheOwner_canNotMakeIt() {
        assertThatThrownBy(() -> service.ensure(READER, RECIPE, CookLanguage.TE)).isInstanceOf(RecipeAccessDeniedException.class);
        assertThat(requests).isEmpty();
    }

    @Test
    void privateRecipe_canNotBeReadByOthers() {
        recipe.setVisibility(Visibility.PRIVATE);

        assertThatThrownBy(() -> service.get(READER, RECIPE, CookLanguage.TE)).isInstanceOf(RecipeAccessDeniedException.class);
    }

    @Test
    void changedStep_isTheOnlyOneMadeAgain_andUndoingItNeedsNothing() {
        service.ensure(OWNER, RECIPE, CookLanguage.TE);
        requests.clear();
        fieldsOf("boil").put("summary", "Now boil the rice for 12 minutes.");

        CookTranslationDTO outdated = service.get(READER, RECIPE, CookLanguage.TE);
        assertThat(outdated.status()).isEqualTo(CookTranslationDTO.Status.OUTDATED);
        assertThat(outdated.changed()).isEqualTo(1);
        assertThat(outdated.texts()).isEmpty();

        fieldsOf("boil").put("summary", "Now boil the rice.");
        assertThat(service.get(READER, RECIPE, CookLanguage.TE).status()).isEqualTo(CookTranslationDTO.Status.READY);

        fieldsOf("boil").put("summary", "Now boil the rice for 12 minutes.");
        CookTranslationDTO updated = service.ensure(OWNER, RECIPE, CookLanguage.TE);
        assertThat(updated.texts().get("1:boil").get("spoken")).contains("12");
        assertThat(requests).singleElement().satisfies(request ->
                assertThat(request.getUserPrompt()).contains("boil the rice").doesNotContain("onion"));
    }

    @Test
    void newPictureOrAmount_needsNoUpdate() {
        service.ensure(OWNER, RECIPE, CookLanguage.TE);
        fieldsOf("fry").put("durationValue", "9");
        process.getNodes().get(0).getData().put("imageUrl", "https://example.test/new.png");

        assertThat(service.get(OWNER, RECIPE, CookLanguage.TE).status()).isEqualTo(CookTranslationDTO.Status.READY);
    }

    @Test
    void wrongAnswers_areAskedForOnceMore() {
        BiFunction<String, String, String> good = model;
        model = (id, text) -> requests.size() == 1 && text.contains("5 minutes") ? "వంట" : good.apply(id, text);

        assertThat(service.ensure(OWNER, RECIPE, CookLanguage.TE).status()).isEqualTo(CookTranslationDTO.Status.READY);

        assertThat(requests).hasSize(2);
        assertThat(requests.get(1).getUserPrompt()).contains("the number 5 is missing").doesNotContain("boil the rice");
    }

    @Test
    void englishTwice_failsWithoutStoringAnything_andCanBeTriedAgain() {
        BiFunction<String, String, String> good = model;
        model = (id, text) -> text;
        assertThatThrownBy(() -> service.ensure(OWNER, RECIPE, CookLanguage.TE)).isInstanceOf(RecipeProcessAiException.class);
        CookTranslationDTO failed = service.get(OWNER, RECIPE, CookLanguage.TE);
        assertThat(failed.status()).isEqualTo(CookTranslationDTO.Status.MISSING);
        assertThat(failed.running()).isFalse();

        model = good;
        assertThat(service.ensure(OWNER, RECIPE, CookLanguage.TE).status()).isEqualTo(CookTranslationDTO.Status.READY);
    }

    @Test
    void secondClick_whileItIsBeingMade_makesNothing() {
        store.claim(RECIPE, CookLanguage.TE, "other", Instant.now(), Instant.now().plusSeconds(60));

        CookTranslationDTO state = service.ensure(OWNER, RECIPE, CookLanguage.TE);

        assertThat(state.running()).isTrue();
        assertThat(requests).isEmpty();
    }

    @Test
    void copy_hasTheTranslationToo_andDeletingRemovesIt() {
        service.ensure(OWNER, RECIPE, CookLanguage.TE);
        int made = requests.size();

        service.onRecipeCopied(new RecipeCopiedEvent(RECIPE, COPY, READER, Map.of(1L, 2L),
                Map.of(1L, Map.of("fry", "fry2", "boil", "boil2", "done", "done2"))));

        CookTranslationDTO copy = service.get(READER, COPY, CookLanguage.TE);
        assertThat(copy.status()).isEqualTo(CookTranslationDTO.Status.READY);
        assertThat(copy.canCreate()).isTrue();
        assertThat(copy.texts()).containsKeys("2:fry2", "2:done2", "name:onion");
        assertThat(requests).hasSize(made);

        service.onRecipesDeleted(new RecipeDeletedEvent(List.of(RECIPE), OWNER));
        assertThat(store.find(RECIPE, CookLanguage.TE)).isEmpty();
        verify(voices).deleteByRecipeIds(List.of(RECIPE));
        assertThat(store.find(COPY, CookLanguage.TE)).isPresent();
    }

    /** The recipe has an English voice, and Telugu costs a credit for each step. */
    private void withVoice() {
        when(voices.speaks("te")).thenReturn(true);
        when(voices.hasEnglishVoice(RECIPE)).thenReturn(true);
        when(voices.creditsFor(eq("te"), anyInt())).thenAnswer(call -> call.getArgument(1));
        when(voices.list(eq(RECIPE), eq("te"), anyList())).thenAnswer(call -> {
            List<TranslatedStep> steps = call.getArgument(2);
            return steps.stream().map(step -> StepNarrationResponseDTO.builder().stepId(step.id())
                    .status(step.text() != null && step.text().equals(spoken.get(step.id())) ? "READY" : "NOT_GENERATED").build()).toList();
        });
        doAnswer(call -> {
            List<TranslatedStep> steps = call.getArgument(3);
            steps.forEach(step -> spoken.put(step.id(), step.text()));
            return null;
        }).when(voices).make(eq(OWNER), eq(RECIPE), eq("te"), anyList());
    }

    @Test
    void voice_isMadeWithTheWords_forOnePriceShownBefore() {
        withVoice();
        CookTranslationDTO before = service.get(OWNER, RECIPE, CookLanguage.TE);
        assertThat(before.credits()).isEqualTo(3);
        assertThat(before.voice()).isEqualTo(new CookTranslationDTO.Voice(CookTranslationDTO.VoiceStatus.MISSING, 2));

        CookTranslationDTO made = service.ensure(OWNER, RECIPE, CookLanguage.TE);

        assertThat(made.voice()).isEqualTo(new CookTranslationDTO.Voice(CookTranslationDTO.VoiceStatus.READY, 0));
        assertThat(made.credits()).isZero();
        // Steps only: a check is never spoken, as in English.
        assertThat(spoken).containsOnlyKeys("1:fry", "1:boil").containsEntry("1:fry", made.texts().get("1:fry").get("spoken"));
        assertThat(service.voice(READER, RECIPE, CookLanguage.TE)).extracting(StepNarrationResponseDTO::getStatus).containsOnly("READY");
    }

    @Test
    void voice_isAskedForAgainOnlyForTheChangedStep() {
        withVoice();
        service.ensure(OWNER, RECIPE, CookLanguage.TE);
        fieldsOf("boil").put("summary", "Now boil the rice for 12 minutes.");

        CookTranslationDTO outdated = service.get(OWNER, RECIPE, CookLanguage.TE);

        assertThat(outdated.status()).isEqualTo(CookTranslationDTO.Status.OUTDATED);
        assertThat(outdated.voice().missing()).isEqualTo(1);
        assertThat(outdated.credits()).isEqualTo(2);
        service.ensure(OWNER, RECIPE, CookLanguage.TE);
        assertThat(spoken.get("1:boil")).contains("12");
    }

    @Test
    void tooFewCredits_makeNothingAtAll() {
        withVoice();
        credits.setAvailableBalance(2);

        assertThatThrownBy(() -> service.ensure(OWNER, RECIPE, CookLanguage.TE)).isInstanceOf(NotEnoughCreditsException.class)
                .hasMessage("This needs 3 credits and you have 2.");

        assertThat(requests).isEmpty();
        assertThat(spoken).isEmpty();
    }

    @Test
    void secondClick_joinsTheRunningOne_evenWhenItsCreditsAreAlreadySetAside() {
        withVoice();
        store.claim(RECIPE, CookLanguage.TE, "first", Instant.now(), Instant.now().plusSeconds(60));
        credits.setAvailableBalance(0);

        assertThat(service.ensure(OWNER, RECIPE, CookLanguage.TE).running()).isTrue();
        assertThat(requests).isEmpty();
    }

    @Test
    void voiceThatCanNotStart_leavesTheWords_andCanBeMadeLaterOnItsOwn() {
        withVoice();
        doThrow(new IllegalStateException("away")).doNothing().when(voices).make(any(), any(), any(), anyList());

        CookTranslationDTO made = service.ensure(OWNER, RECIPE, CookLanguage.TE);
        assertThat(made.status()).isEqualTo(CookTranslationDTO.Status.READY);
        assertThat(made.running()).isFalse();
        assertThat(made.voice().status()).isEqualTo(CookTranslationDTO.VoiceStatus.MISSING);
        assertThat(made.credits()).isEqualTo(2);

        int asked = requests.size();
        service.ensure(OWNER, RECIPE, CookLanguage.TE);
        assertThat(requests).hasSize(asked);
        verify(voices, times(2)).make(eq(OWNER), eq(RECIPE), eq("te"), anyList());
    }

    @Test
    void recipeWithoutAnEnglishVoice_getsOnlyTheWords() {
        withVoice();
        when(voices.hasEnglishVoice(RECIPE)).thenReturn(false);

        assertThat(service.get(OWNER, RECIPE, CookLanguage.TE).credits()).isEqualTo(1);
        assertThat(service.ensure(OWNER, RECIPE, CookLanguage.TE).voice().status()).isEqualTo(CookTranslationDTO.VoiceStatus.NONE);
        assertThat(spoken).isEmpty();
    }

    @Test
    void privateRecipesVoice_canNotBeHeardByOthers() {
        recipe.setVisibility(Visibility.PRIVATE);

        assertThatThrownBy(() -> service.voice(READER, RECIPE, CookLanguage.TE)).isInstanceOf(RecipeAccessDeniedException.class);
    }

    @Test
    void longRecipe_isSentInParts() {
        List<CookText> texts = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            texts.add(new CookText("1:" + i, Map.of("spoken", "x".repeat(1000))));
        }

        assertThat(CookTranslator.partsOf(texts)).hasSize(4).allSatisfy(part -> assertThat(part.size()).isLessThanOrEqualTo(3));
    }

    private String answerTo(AiRequest request) throws RuntimeException {
        try {
            String prompt = request.getUserPrompt();
            JsonNode asked = JSON.readTree(prompt.substring(prompt.indexOf("{\"texts\"")));
            ArrayNode texts = JSON.createArrayNode();
            for (JsonNode line : asked.get("texts")) {
                String answer = model.apply(line.get("id").asText(), line.get("text").asText());
                if (answer != null) {
                    texts.addObject().put("id", line.get("id").asText()).put("text", answer);
                }
            }
            return JSON.writeValueAsString(Map.of("texts", texts));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The real collector; only what the visualization service reads from a step is pretended. */
    private static CookTextCollector collector() {
        RecipeProcessVisualizationService source = mock(RecipeProcessVisualizationService.class);
        when(source.prepareStepContexts(anyList())).thenAnswer(call -> {
            List<Process> processes = call.getArgument(0);
            return processes.stream().map(each -> new RecipeProcessVisualizationService.ProcessStepPreparation(each,
                    each.getNodes().stream().filter(node -> node.getKind() == ProcessNodeKind.STEP)
                            .map(node -> new RecipeProcessVisualizationService.StepContext(node, inputOf(node))).toList())).toList();
        });
        return new CookTextCollector(source, new NarrationScriptBuilder(new NarrationProperties()));
    }

    private static RecipeProcessVisualizationInput inputOf(Process.ProcessNode node) {
        Map<?, ?> step = (Map<?, ?>) node.getData().get("step");
        return new RecipeProcessVisualizationInput("Fry", List.of(new IngredientTarget("Onion", "2", "", "")), List.of(),
                "", (String) step.get("expectedOutput"), "", "", step.get("durationValue") + " min", "", "fry", (String) step.get("summary"));
    }

    private Process copyOfProcess() {
        Process copy = new Process();
        copy.setId(2L);
        copy.setRecipeId(COPY);
        copy.setName(process.getName());
        for (Process.ProcessNode node : process.getNodes()) {
            Process.ProcessNode copied = new Process.ProcessNode();
            copied.setId(node.getId() + "2");
            copied.setKind(node.getKind());
            copied.setData(node.getData());
            copy.getNodes().add(copied);
        }
        return copy;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fieldsOf(String nodeId) {
        return (Map<String, Object>) process.getNodes().stream().filter(node -> node.getId().equals(nodeId)).findFirst()
                .orElseThrow().getData().get("step");
    }

    private static Process.ProcessNode step(String id, String title, String summary, String result) {
        Map<String, Object> fields = new HashMap<>(Map.of("title", title, "summary", summary, "expectedOutput", result, "durationValue", "5",
                "actionOn", Map.of("ingredients", List.of(Map.of("ingredientId", "107", "unit", "custom", "customUnit", "a pinch")))));
        return node(id, ProcessNodeKind.STEP, new HashMap<>(Map.of("step", fields)));
    }

    private static Process.ProcessNode check() {
        return node("done", ProcessNodeKind.CONDITION, new HashMap<>(Map.of("condition",
                Map.of("question", "Is the rice soft?", "notes", "Press one grain."))));
    }

    private static Process.ProcessNode node(String id, ProcessNodeKind kind, Map<String, Object> data) {
        Process.ProcessNode node = new Process.ProcessNode();
        node.setId(id);
        node.setKind(kind);
        node.setData(data);
        return node;
    }

    private static final class InMemoryStore extends CookTranslationStore {
        private final Map<String, CookTranslation> records = new LinkedHashMap<>();

        InMemoryStore() {
            super(null);
        }

        @Override
        public Optional<CookTranslation> find(Long recipeId, CookLanguage language) {
            return Optional.ofNullable(records.get(CookTranslation.idOf(recipeId, language)));
        }

        @Override
        public List<CookTranslation> findByRecipeId(Long recipeId) {
            return records.values().stream().filter(record -> record.getRecipeId().equals(recipeId)).toList();
        }

        @Override
        public boolean claim(Long recipeId, CookLanguage language, String token, Instant now, Instant until) {
            CookTranslation record = records.computeIfAbsent(CookTranslation.idOf(recipeId, language), id -> {
                CookTranslation first = new CookTranslation();
                first.setId(id);
                first.setRecipeId(recipeId);
                first.setLanguage(language.code());
                return first;
            });
            if (record.getRunningUntil() != null && record.getRunningUntil().isAfter(now)) {
                return false;
            }
            record.setRunToken(token);
            record.setRunningUntil(until);
            return true;
        }

        @Override
        public boolean save(Long recipeId, CookLanguage language, String token, List<CookTranslation.Item> items, Instant now) {
            Optional<CookTranslation> record = ofRun(recipeId, language, token);
            record.ifPresent(own -> own.setItems(items));
            return record.isPresent();
        }

        @Override
        public void release(Long recipeId, CookLanguage language, String token) {
            ofRun(recipeId, language, token).ifPresent(record -> {
                record.setRunToken(null);
                record.setRunningUntil(null);
            });
        }

        @Override
        public boolean insertIfAbsent(CookTranslation translation) {
            return records.putIfAbsent(translation.getId(), translation) == null;
        }

        @Override
        public void deleteByRecipeIds(Collection<Long> recipeIds) {
            records.values().removeIf(record -> recipeIds.contains(record.getRecipeId()));
        }

        private Optional<CookTranslation> ofRun(Long recipeId, CookLanguage language, String token) {
            return find(recipeId, language).filter(record -> token.equals(record.getRunToken()));
        }
    }
}
