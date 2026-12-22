package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeCatalogDigestService;
import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeChatContextService;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantScope;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThreadRepository;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.HealthProfileService;
import com.processVisualisation.virtualKitchen.ai.platform.config.AiGenerationParamsProperties;
import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestOutcome;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestQueueService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiJsonResponseSupport;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionOutcome;
import com.processVisualisation.virtualKitchen.ai.provider.AiClient;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiRequest;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiResponse;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

/**
 * The recipe assistant: answers a message in a user's general thread or in a recipe's thread, with the recipe (or the
 * list of readable recipes) and the user's health profile as context, and saves both messages to the thread.
 * <p>
 * Runs synchronously through {@link AiRequestQueueService#executeBounded} (model choice by quality level, credits,
 * retries, analytics), like {@code RecipeProcessEditService}: one call, validated, with one retry-with-feedback.
 * Nothing is saved when the call fails, so the client can simply send the message again.
 */
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);
    static final String CONTEXT = "assistant-chat";
    static final int MAX_FOCUS = 6;
    static final int MAX_FOCUS_LENGTH = 40;

    private final AssistantThreadRepository threads;
    private final RecipeTemplateRepository recipes;
    private final HealthProfileService healthProfiles;
    private final RecipeChatContextService recipeContext;
    private final RecipeCatalogDigestService catalog;
    private final AssistantPromptBuilder prompts;
    private final RecipeCreatorPromptBuilder creatorPrompts;
    private final AiRequestQueueService queue;
    private final AiClientResolver clientResolver;
    private final AiJsonResponseSupport responseSupport;

    private AiGenerationParamsProperties generationParams = new AiGenerationParamsProperties();
    private Clock clock = Clock.systemUTC();

    public AssistantService(AssistantThreadRepository threads, RecipeTemplateRepository recipes,
                            HealthProfileService healthProfiles, RecipeChatContextService recipeContext,
                            RecipeCatalogDigestService catalog, AssistantPromptBuilder prompts,
                            RecipeCreatorPromptBuilder creatorPrompts, AiRequestQueueService queue, AiClientResolver clientResolver,
                            AiJsonResponseSupport responseSupport) {
        this.threads = threads;
        this.recipes = recipes;
        this.healthProfiles = healthProfiles;
        this.recipeContext = recipeContext;
        this.catalog = catalog;
        this.prompts = prompts;
        this.creatorPrompts = creatorPrompts;
        this.queue = queue;
        this.clientResolver = clientResolver;
        this.responseSupport = responseSupport;
    }

    @Autowired
    void setGenerationParams(AiGenerationParamsProperties generationParams) {
        this.generationParams = generationParams;
    }

    void setClock(Clock clock) {
        this.clock = clock;
    }

    /** The user's thread, or an empty unsaved one. Recipe threads need read access to the recipe. */
    public AssistantThread thread(Long userId, AssistantScope scope, Long recipeId) {
        Long key = threadRecipeId(scope, recipeId);
        if (scope == AssistantScope.RECIPE) readableRecipe(userId, key);
        return threads.findByUserIdAndScopeAndRecipeId(userId, scope, key).orElseGet(() -> newThread(userId, scope, key));
    }

    /** "New chat": forgets the thread. */
    public void clear(Long userId, AssistantScope scope, Long recipeId) {
        threads.deleteByUserIdAndScopeAndRecipeId(userId, scope, threadRecipeId(scope, recipeId));
    }

    public Exchange send(Long userId, AssistantScope scope, Long recipeId, String text, List<String> focus,
                         String clientMessageId) {
        return send(userId, scope, recipeId, text, focus, null, clientMessageId);
    }

    /**
     * @param focus           one-off focus chips such as "Low sodium" (may be null)
     * @param preferences     the recipe creator's options ({@link AssistantScope#CREATE} only; may be null)
     * @param clientMessageId the client's id for this message, used as the AI request's idempotency key
     * @return the saved user message and the assistant's reply
     */
    public Exchange send(Long userId, AssistantScope scope, Long recipeId, String text, List<String> focus,
                         CreatorPreferences preferences, String clientMessageId) {
        if (!StringUtils.hasText(text)) throw new IllegalArgumentException("Type a message first");
        Long key = threadRecipeId(scope, recipeId);
        List<String> cleanFocus = cleanFocus(focus);
        if (scope == AssistantScope.CREATE && preferences != null) {
            for (String label : preferences.labels()) if (!cleanFocus.contains(label)) cleanFocus.add(label);
        }

        String context;
        String recipeName = null;
        Map<Long, RecipeCatalogDigestService.Candidate> candidates = Map.of();
        if (scope == AssistantScope.RECIPE) {
            RecipeTemplate recipe = readableRecipe(userId, key);
            recipeName = recipe.getName();
            context = recipeContext.describe(recipe);
        } else {
            RecipeCatalogDigestService.Digest digest = catalog.digest(userId, text);
            candidates = digest.candidates();
            context = digest.text();
            if (digest.total() > digest.candidates().size()) {
                context += "\n(" + (digest.total() - digest.candidates().size())
                        + " more recipes are not listed; these matched the question best)";
            }
        }
        String profile = healthProfiles.forAi(userId).map(HealthProfileService::promptSummary).orElse(null);

        AssistantThread thread = threads.findByUserIdAndScopeAndRecipeId(userId, scope, key)
                .orElseGet(() -> newThread(userId, scope, key));
        String userPrompt = scope == AssistantScope.CREATE
                ? creatorPrompts.userPrompt(profile, cleanFocus, context, latestDraft(thread), thread.getMessages(), text)
                : prompts.userPrompt(scope, profile, cleanFocus, context,
                        scope == AssistantScope.RECIPE ? latestDraftMessage(thread) : null, thread.getMessages(), text);

        Map<Long, RecipeCatalogDigestService.Candidate> refs = candidates;
        AiRequestOutcome<AssistantThread.Message> outcome = queue.executeBounded(
                userId, AiCapability.TEXT_TO_TEXT, null, clientMessageId, CONTEXT,
                scope == AssistantScope.RECIPE ? String.valueOf(key) : null,
                selection -> runAttempts(selection, scope, userPrompt, text, refs));

        Instant now = clock.instant();
        AssistantThread.Message userMessage = new AssistantThread.Message();
        userMessage.setId(UUID.randomUUID().toString());
        userMessage.setRole(AssistantThread.Role.USER);
        userMessage.setText(text.trim());
        userMessage.setContext(cleanFocus);
        userMessage.setCreatedAt(now);
        AssistantThread.Message reply = outcome.value();
        reply.setId(UUID.randomUUID().toString());
        reply.setCreatedAt(now.plusMillis(1));
        if (scope == AssistantScope.RECIPE && staysDifferentDish(reply, latestDraftMessage(thread), recipeName)) {
            reply.setDifferentDish(true);
        }

        thread.append(userMessage, reply);
        thread.setUpdatedAt(now);
        threads.save(thread);
        return new Exchange(userMessage, reply);
    }

    /** Records that the user applied some of a reply's suggestions, and to which recipe version. */
    public AssistantThread.Message markApplied(Long userId, Long recipeId, String messageId, List<String> suggestionIds,
                                               Long versionId) {
        AssistantThread thread = threads.findByUserIdAndScopeAndRecipeId(userId, AssistantScope.RECIPE, recipeId)
                .orElseThrow(() -> new NoSuchElementException("No assistant thread for recipe " + recipeId));
        AssistantThread.Message message = thread.getMessages().stream()
                .filter(m -> m.getId().equals(messageId) && m.getRole() == AssistantThread.Role.ASSISTANT)
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("No assistant message " + messageId));
        List<String> known = new ArrayList<>(message.getSuggestions().stream().map(AssistantThread.Suggestion::id).toList());
        // Another dish becomes a recipe of its own; it is never applied to this one.
        if (message.getDraft() != null && !message.isDifferentDish()) known.add(AssistantThread.DRAFT_ID);
        List<String> applied = suggestionIds == null ? List.of()
                : suggestionIds.stream().filter(known::contains).distinct().toList();
        if (applied.isEmpty()) throw new IllegalArgumentException("Pick at least one suggestion");
        Integer versionNumber = null;
        if (versionId != null) {
            RecipeTemplate version = recipes.findById(versionId)
                    .filter(r -> r.isOwnedBy(userId))
                    .orElseThrow(() -> new IllegalArgumentException("Unknown recipe version"));
            versionNumber = version.effectiveVersionNumber();
        }
        message.setApplied(new AssistantThread.Applied(applied, versionId, versionNumber, clock.instant()));
        thread.setUpdatedAt(clock.instant());
        threads.save(thread);
        return message;
    }

    private AssistantThread.Message runAttempts(ModelSelectionOutcome selection, AssistantScope scope, String userPrompt,
                                                String text, Map<Long, RecipeCatalogDigestService.Candidate> candidates) {
        AiClient client = clientResolver.resolveTextClient(selection.model());
        String modelId = selection.model().getProviderModelId();

        Attempt first = attempt(client, modelId, scope, userPrompt, text, candidates, false);
        if (first.result() != null) return first.result();

        log.warn("event=assistant_validation_failed attempt=1 willRetry=true promptVersion={} errorCount={}",
                promptVersion(scope), first.errors().size());
        String retryPrompt = prompts.retryPrompt(userPrompt, first.raw(), first.errors());
        Attempt second = attempt(client, modelId, scope, retryPrompt, text, candidates, true);
        if (second.result() != null) return second.result();

        log.warn("event=assistant_validation_failed attempt=2 willRetry=false promptVersion={} errorCount={}",
                promptVersion(scope), second.errors().size());
        throw new AssistantReplyException("The assistant could not answer that. Please try again.");
    }

    private Attempt attempt(AiClient client, String modelId, AssistantScope scope, String userPrompt, String text,
                            Map<Long, RecipeCatalogDigestService.Candidate> candidates, boolean retry) {
        boolean create = scope == AssistantScope.CREATE;
        AiGenerationParamsProperties.Call params = create ? generationParams.getRecipeCreator() : generationParams.getAssistant();
        String operation = create ? "RECIPE_CREATOR_CHAT" : "RECIPE_ASSISTANT_CHAT";
        AiRequest request = AiRequest.builder()
                .model(modelId)
                .systemPrompt(create ? creatorPrompts.systemPrompt() : prompts.systemPrompt())
                .cacheSystemPrompt(true)
                .userPrompt(userPrompt)
                .temperature(params.getTemperature())
                .maxTokens(params.getMaxTokens())
                .responseFormat("json_object")
                .responseSchema(create ? RecipeCreatorReplyOutput.jsonSchema() : AssistantReplyOutput.jsonSchema())
                .responseSchemaName(create ? RecipeCreatorReplyOutput.SCHEMA_NAME : AssistantReplyOutput.SCHEMA_NAME)
                .operation(retry ? operation + "_RETRY" : operation)
                .build();
        long start = System.nanoTime();
        AiResponse response = client.chat(request);
        long durationMs = (System.nanoTime() - start) / 1_000_000L;
        String content = response == null ? null : response.getContent();
        if (!StringUtils.hasText(content)) {
            List<String> errors = List.of("AI response content is empty");
            responseSupport.persistAIResponse(CONTEXT, text, response, false, durationMs, errors);
            return new Attempt(null, content, errors);
        }
        try {
            Attempt result;
            if (create) {
                RecipeCreatorReplyValidator.Result r = RecipeCreatorReplyValidator.validate(
                        responseSupport.readValue(content, RecipeCreatorReplyOutput.class), candidates);
                result = new Attempt(r.message(), content, r.errors());
            } else {
                AssistantReplyValidator.Result r = AssistantReplyValidator.validate(
                        responseSupport.readValue(content, AssistantReplyOutput.class), scope, candidates);
                result = new Attempt(r.message(), content, r.errors());
            }
            responseSupport.persistAIResponse(CONTEXT, text, response, result.result() != null, durationMs, result.errors());
            return result;
        } catch (Exception e) {
            List<String> errors = List.of("Invalid JSON: " + e.getMessage());
            responseSupport.persistAIResponse(CONTEXT, text, response, false, durationMs, errors);
            return new Attempt(null, content, errors);
        }
    }

    /**
     * Whether a recipe card is a changed version of the different dish before it ("Boiled egg curry" → "Chicken and
     * boiled egg curry"), whatever the model said: its title still has every word of that dish's title. Without this,
     * a missed "different dish" would let the card replace the open recipe's steps.
     */
    static boolean staysDifferentDish(AssistantThread.Message reply, AssistantThread.Message latestDraft, String recipeName) {
        if (reply.getDraft() == null || latestDraft == null || !latestDraft.isDifferentDish()) return false;
        Set<String> dish = titleWords(latestDraft.getDraft().title());
        return !dish.isEmpty() && titleWords(reply.getDraft().title()).containsAll(dish)
                && !titleWords(recipeName).containsAll(dish);
    }

    private static Set<String> titleWords(String title) {
        Set<String> words = new HashSet<>();
        if (title == null) return words;
        for (String word : title.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}]+")) {
            if (!word.isEmpty()) words.add(word);
        }
        return words;
    }

    /** The draft of the latest assistant message that has one: the recipe the user is refining. */
    static AssistantThread.RecipeDraft latestDraft(AssistantThread thread) {
        AssistantThread.Message message = latestDraftMessage(thread);
        return message == null ? null : message.getDraft();
    }

    private static AssistantThread.Message latestDraftMessage(AssistantThread thread) {
        List<AssistantThread.Message> messages = thread.getMessages();
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).getDraft() != null) return messages.get(i);
        }
        return null;
    }

    private static String promptVersion(AssistantScope scope) {
        return scope == AssistantScope.CREATE ? RecipeCreatorPromptBuilder.PROMPT_VERSION : AssistantPromptBuilder.PROMPT_VERSION;
    }

    private RecipeTemplate readableRecipe(Long userId, Long recipeId) {
        RecipeTemplate recipe = recipes.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        if (!recipe.isReadableBy(userId)) {
            throw new RecipeAccessDeniedException("You can't open this recipe");
        }
        return recipe;
    }

    private static Long threadRecipeId(AssistantScope scope, Long recipeId) {
        if (scope == null) throw new IllegalArgumentException("scope is required");
        if (scope == AssistantScope.RECIPE && recipeId == null) throw new IllegalArgumentException("recipeId is required");
        return scope == AssistantScope.RECIPE ? recipeId : null;
    }

    private AssistantThread newThread(Long userId, AssistantScope scope, Long recipeId) {
        AssistantThread thread = new AssistantThread();
        thread.setUserId(userId);
        thread.setScope(scope);
        thread.setRecipeId(recipeId);
        thread.setCreatedAt(clock.instant());
        return thread;
    }

    static List<String> cleanFocus(List<String> focus) {
        List<String> out = new ArrayList<>();
        if (focus == null) return out;
        for (String f : focus) {
            if (!StringUtils.hasText(f)) continue;
            String item = f.trim();
            if (item.length() > MAX_FOCUS_LENGTH) throw new IllegalArgumentException("Focus labels are at most " + MAX_FOCUS_LENGTH + " characters");
            if (!out.contains(item)) out.add(item);
        }
        if (out.size() > MAX_FOCUS) throw new IllegalArgumentException("Pick at most " + MAX_FOCUS + " focus options");
        return out;
    }

    public record Exchange(AssistantThread.Message userMessage, AssistantThread.Message reply) {
    }

    private record Attempt(AssistantThread.Message result, String raw, List<String> errors) {
    }
}
