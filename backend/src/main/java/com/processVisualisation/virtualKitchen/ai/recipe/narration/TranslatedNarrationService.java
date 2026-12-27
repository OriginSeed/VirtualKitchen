package com.processVisualisation.virtualKitchen.ai.recipe.narration;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundle;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundleScope;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundleService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.routing.NoAvailableModelException;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.NarrationScriptBuilder.NarrationScript;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.dto.StepNarrationResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.model.StepNarration;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.model.StepNarrationStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.storage.NarrationAudioStorage;
import com.processVisualisation.virtualKitchen.common.concurrent.NamedTask;
import com.processVisualisation.virtualKitchen.common.concurrent.TaskPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Cook mode's voice in another language than English. The recordings are made, stored and reused like the English
 * ones ({@link StepNarrationService}), beside them; only the model and the price are the language's own
 * ({@code ai.narration.languages}). Who may ask for one is checked by the caller.
 */
@Service
public class TranslatedNarrationService {

    private static final Logger log = LoggerFactory.getLogger(TranslatedNarrationService.class);
    private static final Set<String> HERE_OR_ON_ITS_WAY =
            Set.of(StepNarrationStatus.READY.name(), StepNarrationStatus.GENERATING.name());

    private final StepNarrationService narrations;
    private final NarrationScriptBuilder scriptBuilder;
    private final StepNarrationStore store;
    private final NarrationAudioStorage storage;
    private final AiModelRegistry models;
    private final CreditBundleService creditBundles;
    private final NarrationProperties properties;
    private final TaskPool filePool;

    public TranslatedNarrationService(StepNarrationService narrations, NarrationScriptBuilder scriptBuilder,
                                      StepNarrationStore store, NarrationAudioStorage storage, AiModelRegistry models,
                                      CreditBundleService creditBundles, NarrationProperties properties,
                                      @Qualifier("recipeFilesTaskPool") TaskPool filePool) {
        this.narrations = narrations;
        this.scriptBuilder = scriptBuilder;
        this.store = store;
        this.storage = storage;
        this.models = models;
        this.creditBundles = creditBundles;
        this.properties = properties;
        this.filePool = filePool;
    }

    /** @param text the step's words in the language, or null while it has none */
    public record TranslatedStep(Long processId, String stepId, String text) {

        /** The step's id in the whole recipe. */
        public String id() {
            return processId + ":" + stepId;
        }
    }

    /** Whether the language has a voice, and its model is switched on. */
    public boolean speaks(String language) {
        return modelOf(language).isPresent();
    }

    public boolean hasEnglishVoice(Long recipeId) {
        return store.hasEnglish(recipeId);
    }

    /** What a voice for this many steps costs. */
    public int creditsFor(String language, int steps) {
        return properties.getLanguages().get(language).creditsFor(steps);
    }

    /** The voice of each step, by {@link TranslatedStep#id()} and in the given order. Never makes anything. */
    public List<StepNarrationResponseDTO> list(Long recipeId, String language, List<TranslatedStep> steps) {
        Map<String, StepNarration> stored = recordsOf(recipeId, language, steps);
        Instant now = narrations.now();
        return steps.stream()
                .map(step -> narrations.toDto(step.id(), stored.get(keyOf(recipeId, language, step)), scriptBuilder.ofText(step.text()), now))
                .toList();
    }

    /**
     * Starts making the voice of every step that has none for its current words, paid for together. It runs in the
     * background; a step that fails leaves the others alone, and costs nothing.
     *
     * @throws NoAvailableModelException when the credits don't suffice
     */
    public void make(Long userId, Long recipeId, String language, List<TranslatedStep> steps) {
        ModelDefinition model = modelOf(language)
                .orElseThrow(() -> new IllegalStateException("No voice for Cook mode in " + language));
        Map<String, StepNarration> stored = recordsOf(recipeId, language, steps);
        Instant now = narrations.now();
        Instant leaseUntil = now.plusMillis(Math.max(properties.getQueuedLeaseMs(), properties.getLeaseMs()));
        List<StepNarrationService.PendingGeneration> pending = new ArrayList<>();
        for (TranslatedStep step : steps) {
            String key = keyOf(recipeId, language, step);
            NarrationScript script = scriptBuilder.ofText(step.text());
            if (!script.narratable()
                    || HERE_OR_ON_ITS_WAY.contains(narrations.toDto(step.id(), stored.get(key), script, now).getStatus())) {
                continue;
            }
            String token = UUID.randomUUID().toString();
            store.claim(new StepNarrationStore.Claim(key, recipeId, step.processId(), step.stepId(), script.hash(), token, userId,
                            now, leaseUntil, false, stored.containsKey(key), language))
                    .ifPresent(claimed -> pending.add(new StepNarrationService.PendingGeneration(key, token, script, false)));
        }
        if (pending.isEmpty()) {
            return;
        }
        CreditBundle bundle;
        try {
            bundle = creditBundles.openFixed(userId, model, pending.size(), creditsFor(language, pending.size()),
                            properties.getLanguages().get(language).getStepsPerCredit())
                    .orElseThrow(() -> new NoAvailableModelException(AiCapability.TEXT_TO_SPEECH));
        } catch (RuntimeException e) {
            pending.forEach(each -> store.markFailed(each.key(), each.token(), StepNarrationService.describeFailure(e), narrations.now()));
            throw e;
        }
        log.info("event=translated_narration_requested recipeId={} language={} steps={} modelKey={} reserved={}",
                recipeId, language, pending.size(), model.getKey(), bundle.getReservedCredits());
        try (CreditBundleScope.Scope ignored = CreditBundleScope.open(AiCapability.TEXT_TO_SPEECH, bundle.getId())) {
            narrations.submit(userId, pending, bundle.getId(), model.getKey());
        }
    }

    /** Removes the recipes' recordings in every language but English; the files go in the background. */
    public void deleteByRecipeIds(Collection<Long> recipeIds) {
        for (StepNarration removed : store.deleteTranslated(recipeIds)) {
            if (removed.getStoragePath() != null && storage.backendName().equals(removed.getStorageBackend())) {
                filePool.submit(new NamedTask<>("narration-delete:" + removed.getNarrationKey(), () -> {
                    storage.delete(removed.getStoragePath());
                    return null;
                }));
            }
        }
    }

    private Optional<ModelDefinition> modelOf(String language) {
        return Optional.ofNullable(properties.getLanguages().get(language))
                .flatMap(settings -> models.find(settings.getModel()))
                .filter(model -> model.isEnabled() && model.getCapability() == AiCapability.TEXT_TO_SPEECH);
    }

    private Map<String, StepNarration> recordsOf(Long recipeId, String language, List<TranslatedStep> steps) {
        return store.findAll(steps.stream().map(step -> keyOf(recipeId, language, step)).toList()).stream()
                .collect(Collectors.toMap(StepNarration::getNarrationKey, Function.identity(), (a, b) -> a));
    }

    private static String keyOf(Long recipeId, String language, TranslatedStep step) {
        return StepNarrationService.narrationKey(recipeId, step.stepId(), language);
    }
}
