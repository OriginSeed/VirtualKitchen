package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestOutcome;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestQueueService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.TranslatedNarrationService;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.TranslatedNarrationService.TranslatedStep;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.dto.StepNarrationResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.model.StepNarrationStatus;
import com.processVisualisation.virtualKitchen.common.logging.FailureLogger;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeCopiedEvent;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeDeletedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cook mode in Telugu or Hindi: the recipe's texts are translated once, stored beside it, and read by everybody who
 * can open the recipe. Only the owner can make or update a translation, for one text request's credits and the price of
 * the language's voice. After an edit, only what changed is made again. The recipe itself is never written.
 */
@Service
public class CookTranslationService {

    private static final Logger log = LoggerFactory.getLogger(CookTranslationService.class);
    private static final String CORRELATION_TYPE = "cook-translation";

    /** Longer than any text request may take; after that a run is taken as dead (the server restarted). */
    private static final Duration MAX_RUN = Duration.ofMinutes(10);

    private final RecipeTemplateRepository recipeRepository;
    private final ProcessRepository processRepository;
    private final CookTextCollector collector;
    private final CookTranslator translator;
    private final CookTranslationStore store;
    private final AiRequestQueueService queueService;
    private final AiClientResolver clientResolver;
    private final PreferredModelResolver modelResolver;
    private final TranslatedNarrationService narrations;
    private final CreditService creditService;

    public CookTranslationService(RecipeTemplateRepository recipeRepository, ProcessRepository processRepository,
                                  CookTextCollector collector, CookTranslator translator, CookTranslationStore store,
                                  AiRequestQueueService queueService, AiClientResolver clientResolver,
                                  PreferredModelResolver modelResolver, TranslatedNarrationService narrations,
                                  CreditService creditService) {
        this.recipeRepository = recipeRepository;
        this.processRepository = processRepository;
        this.collector = collector;
        this.translator = translator;
        this.store = store;
        this.queueService = queueService;
        this.clientResolver = clientResolver;
        this.modelResolver = modelResolver;
        this.narrations = narrations;
        this.creditService = creditService;
    }

    /** The recipe's texts in the language, or what is missing. Never makes anything. */
    public CookTranslationDTO get(Long userId, Long recipeId, CookLanguage language) {
        RecipeTemplate recipe = requireReadable(recipeId, userId);
        return describe(userId, recipe, language, textsOf(recipeId), store.find(recipeId, language));
    }

    /** The voice of every step whose words are translated, by recipe-wide step id. Never makes anything. */
    public List<StepNarrationResponseDTO> voice(Long userId, Long recipeId, CookLanguage language) {
        requireReadable(recipeId, userId);
        return narrations.list(recipeId, language.code(), stepsToSpeak(textsOf(recipeId), itemsOf(store.find(recipeId, language))));
    }

    /**
     * Makes what is missing: returns once the texts are there, while their voice is still being made. A call while the
     * texts are already being made returns at once.
     */
    public CookTranslationDTO ensure(Long userId, Long recipeId, CookLanguage language) {
        RecipeTemplate recipe = findRecipe(recipeId);
        if (!recipe.isOwnedBy(userId)) {
            throw new RecipeAccessDeniedException("Only the owner of this recipe can translate it");
        }
        List<CookText> texts = textsOf(recipeId);
        CookTranslationDTO state = describe(userId, recipe, language, texts, store.find(recipeId, language));
        // A run under way has its credits set aside already, so it is not measured against what is left.
        if (state.running() || state.status() == CookTranslationDTO.Status.READY && state.voice().missing() == 0) {
            return state;
        }
        requireCredits(userId, state.credits());
        String token = UUID.randomUUID().toString();
        Instant now = Instant.now();
        if (store.claim(recipeId, language, token, now, now.plus(MAX_RUN))) {
            try {
                // Read again now that the run is ours: another one may have just finished.
                Optional<CookTranslation> stored = store.find(recipeId, language);
                List<CookText> wanted = missing(texts, stored);
                List<CookTranslation.Item> items = itemsOf(stored).values().stream().toList();
                if (!wanted.isEmpty()) {
                    items = merge(texts, stored, translate(userId, recipeId, language, wanted));
                    if (!store.save(recipeId, language, token, items, Instant.now())) {
                        return get(userId, recipeId, language);
                    }
                    log.info("event=cook_translation_ready recipeId={} language={} translated={} total={}",
                            recipeId, language.code(), wanted.size(), texts.size());
                }
                startVoice(userId, recipeId, language, stepsToSpeak(texts, byId(items)));
            } finally {
                store.release(recipeId, language, token);
            }
        }
        return get(userId, recipeId, language);
    }

    /** A copy ("Add to my recipes", a new version) says the same things, so it gets the same translations. */
    @EventListener
    public void onRecipeCopied(RecipeCopiedEvent event) {
        try {
            for (CookTranslation source : store.findByRecipeId(event.sourceRecipeId())) {
                if (source.getItems().isEmpty()) {
                    continue;
                }
                CookTranslation copy = new CookTranslation();
                copy.setId(CookTranslation.idOf(event.targetRecipeId(), CookLanguage.of(source.getLanguage())));
                copy.setRecipeId(event.targetRecipeId());
                copy.setLanguage(source.getLanguage());
                copy.setUpdatedAt(source.getUpdatedAt());
                copy.setItems(source.getItems().stream()
                        .flatMap(item -> copiedId(item.id(), event).stream()
                                .map(id -> new CookTranslation.Item(id, item.fingerprint(), item.texts())))
                        .toList());
                store.insertIfAbsent(copy);
            }
        } catch (RuntimeException e) {
            // The copy itself must not fail; its owner can translate it.
            log.warn("event=cook_translation_copy_failed sourceRecipeId={} targetRecipeId={} errorType={}",
                    event.sourceRecipeId(), event.targetRecipeId(), e.getClass().getSimpleName());
        }
    }

    @EventListener
    public void onRecipesDeleted(RecipeDeletedEvent event) {
        try {
            store.deleteByRecipeIds(event.recipeIds());
            narrations.deleteByRecipeIds(event.recipeIds());
        } catch (RuntimeException e) {
            log.warn("event=cook_translation_delete_failed recipeIds={} errorType={}", event.recipeIds(), e.getClass().getSimpleName());
        }
    }

    /** The texts are paid for and stored by now, so a voice that can't start must not hide them. */
    private void startVoice(Long userId, Long recipeId, CookLanguage language, List<TranslatedStep> steps) {
        if (!hasVoice(recipeId, language)) {
            return;
        }
        try {
            narrations.make(userId, recipeId, language.code(), steps);
        } catch (RuntimeException e) {
            FailureLogger.logFailure(log, "cook_voice_not_started", e, "recipeId=" + recipeId + " language=" + language.code());
        }
    }

    /** Checked before anything is made: words without the voice that was offered would be half of what was asked for. */
    private void requireCredits(Long userId, int needed) {
        int available = needed == 0 ? 0 : creditService.getOrCreateAccount(userId).getAvailableBalance();
        if (available < needed) {
            throw new NotEnoughCreditsException(needed, available);
        }
    }

    private Map<String, Map<String, String>> translate(Long userId, Long recipeId, CookLanguage language, List<CookText> texts) {
        AiRequestOutcome<Map<String, Map<String, String>>> outcome = queueService.executeBounded(
                userId, AiCapability.TEXT_TO_TEXT, null, null, CORRELATION_TYPE, CookTranslation.idOf(recipeId, language),
                selection -> translator.translate(texts, language, clientResolver.resolveTextClient(selection.model()),
                        selection.model().getProviderModelId()));
        return outcome.value();
    }

    private CookTranslationDTO describe(Long userId, RecipeTemplate recipe, CookLanguage language, List<CookText> texts,
                                        Optional<CookTranslation> stored) {
        List<CookText> missing = missing(texts, stored);
        boolean made = stored.filter(translation -> !translation.getItems().isEmpty()).isPresent();
        CookTranslationDTO.Status status = missing.isEmpty() ? CookTranslationDTO.Status.READY
                : made ? CookTranslationDTO.Status.OUTDATED : CookTranslationDTO.Status.MISSING;
        Map<String, Map<String, String>> ready = new LinkedHashMap<>();
        if (missing.isEmpty()) {
            Map<String, CookTranslation.Item> items = itemsOf(stored);
            texts.forEach(text -> ready.put(text.id(), items.get(text.id()).texts()));
        }
        boolean running = stored.map(CookTranslation::getRunningUntil).filter(until -> until.isAfter(Instant.now())).isPresent();
        CookTranslationDTO.Voice voice = voiceOf(recipe.getId(), language, texts, stored);
        int credits = (missing.isEmpty() ? 0 : modelResolver.resolveChoice(userId, AiCapability.TEXT_TO_TEXT).creditCost())
                + (voice.missing() == 0 ? 0 : narrations.creditsFor(language.code(), voice.missing()));
        return new CookTranslationDTO(language.code(), status, (int) missing.stream().filter(CookText::isNode).count(), running,
                recipe.isOwnedBy(userId), credits, ready, voice);
    }

    /** A recipe without an English voice isn't offered another one: its owner chose to have none. */
    private boolean hasVoice(Long recipeId, CookLanguage language) {
        return narrations.speaks(language.code()) && narrations.hasEnglishVoice(recipeId);
    }

    private CookTranslationDTO.Voice voiceOf(Long recipeId, CookLanguage language, List<CookText> texts,
                                             Optional<CookTranslation> stored) {
        if (!hasVoice(recipeId, language)) {
            return new CookTranslationDTO.Voice(CookTranslationDTO.VoiceStatus.NONE, 0);
        }
        List<TranslatedStep> steps = stepsToSpeak(texts, itemsOf(stored));
        Map<String, Long> byStatus = narrations.list(recipeId, language.code(), steps).stream()
                .collect(Collectors.groupingBy(StepNarrationResponseDTO::getStatus, Collectors.counting()));
        long ready = byStatus.getOrDefault(StepNarrationStatus.READY.name(), 0L);
        long making = byStatus.getOrDefault(StepNarrationStatus.GENERATING.name(), 0L);
        int missing = (int) (steps.size() - ready - making);
        CookTranslationDTO.VoiceStatus status = making > 0 ? CookTranslationDTO.VoiceStatus.MAKING
                : missing == 0 ? CookTranslationDTO.VoiceStatus.READY
                : byStatus.containsKey(StepNarrationStatus.FAILED.name()) ? CookTranslationDTO.VoiceStatus.FAILED
                : CookTranslationDTO.VoiceStatus.MISSING;
        return new CookTranslationDTO.Voice(status, missing);
    }

    /** Every step English says something for, with its translated words as far as they are up to date. Checks are never spoken. */
    private static List<TranslatedStep> stepsToSpeak(List<CookText> texts, Map<String, CookTranslation.Item> items) {
        return texts.stream()
                .filter(text -> text.isNode() && text.fields().containsKey(CookText.SPOKEN))
                .map(text -> {
                    int colon = text.id().indexOf(':');
                    return new TranslatedStep(Long.valueOf(text.id().substring(0, colon)), text.id().substring(colon + 1),
                            isCurrent(text, items) ? items.get(text.id()).texts().get(CookText.SPOKEN) : null);
                })
                .toList();
    }

    private static List<CookText> missing(List<CookText> texts, Optional<CookTranslation> stored) {
        Map<String, CookTranslation.Item> items = itemsOf(stored);
        return texts.stream().filter(text -> !isCurrent(text, items)).toList();
    }

    /** Whether the stored translation was made from the text as it is now. */
    private static boolean isCurrent(CookText text, Map<String, CookTranslation.Item> items) {
        CookTranslation.Item item = items.get(text.id());
        return item != null && text.fingerprint().equals(item.fingerprint());
    }

    /** The recipe's current texts: the new translations, and the stored ones that still fit. */
    private static List<CookTranslation.Item> merge(List<CookText> texts, Optional<CookTranslation> stored,
                                                    Map<String, Map<String, String>> made) {
        Map<String, CookTranslation.Item> items = itemsOf(stored);
        return texts.stream()
                .map(text -> made.containsKey(text.id())
                        ? new CookTranslation.Item(text.id(), text.fingerprint(), made.get(text.id())) : items.get(text.id()))
                .toList();
    }

    private static Map<String, CookTranslation.Item> itemsOf(Optional<CookTranslation> stored) {
        return stored.map(translation -> byId(translation.getItems())).orElseGet(Map::of);
    }

    private static Map<String, CookTranslation.Item> byId(List<CookTranslation.Item> stored) {
        Map<String, CookTranslation.Item> items = new HashMap<>();
        stored.forEach(item -> items.put(item.id(), item));
        return items;
    }

    /** The id of the same text in the copy; empty for a step that was not copied. */
    private static Optional<String> copiedId(String id, RecipeCopiedEvent event) {
        if (id.startsWith(CookText.NAME_PREFIX)) {
            return Optional.of(id);
        }
        if (id.startsWith(CookText.PROCESS_PREFIX)) {
            Long processId = event.processIdMap().get(Long.valueOf(id.substring(CookText.PROCESS_PREFIX.length())));
            return Optional.ofNullable(processId).map(copied -> CookText.PROCESS_PREFIX + copied);
        }
        int colon = id.indexOf(':');
        Long sourceProcessId = Long.valueOf(id.substring(0, colon));
        Long processId = event.processIdMap().get(sourceProcessId);
        String nodeId = event.nodeIdMaps().getOrDefault(sourceProcessId, Map.of()).get(id.substring(colon + 1));
        return processId == null || nodeId == null ? Optional.empty() : Optional.of(processId + ":" + nodeId);
    }

    private List<CookText> textsOf(Long recipeId) {
        return collector.collect(processRepository.findByRecipeId(recipeId));
    }

    private RecipeTemplate requireReadable(Long recipeId, Long userId) {
        RecipeTemplate recipe = findRecipe(recipeId);
        if (!recipe.isReadableBy(userId)) {
            throw new RecipeAccessDeniedException("You do not have permission to view this recipe");
        }
        return recipe;
    }

    private RecipeTemplate findRecipe(Long recipeId) {
        return recipeRepository.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
    }
}
