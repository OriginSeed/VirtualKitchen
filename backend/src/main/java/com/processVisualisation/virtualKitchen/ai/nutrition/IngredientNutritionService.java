package com.processVisualisation.virtualKitchen.ai.nutrition;

import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestOutcome;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestQueueService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiJsonResponseSupport;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionOutcome;
import com.processVisualisation.virtualKitchen.ai.provider.AiClient;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiRequest;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiResponse;
import com.processVisualisation.virtualKitchen.common.concurrent.NamedTask;
import com.processVisualisation.virtualKitchen.common.concurrent.TaskPool;
import com.processVisualisation.virtualKitchen.store.catalog.IngredientNutritionMissingEvent;
import com.processVisualisation.virtualKitchen.store.catalog.IngredientNutritionUpdatedEvent;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.model.IngredientNutrition;
import com.processVisualisation.virtualKitchen.store.model.IngredientNutrition.Source;
import com.processVisualisation.virtualKitchen.store.model.IngredientNutrition.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Estimates catalog ingredients' average nutrition (per 100 g raw edible portion) with the configured
 * text model, on demand and in batches.
 * <p>
 * The main trigger is a recipe: when its nutrition is calculated and some of its catalog ingredients have
 * no nutrition yet ({@link IngredientNutritionMissingEvent}), exactly those ingredients are estimated
 * together in one AI call (split into chunks of {@code app.nutrition.max-per-call}); ingredients that
 * already have values are simply reused. Each ingredient is claimed atomically first (a lease token on
 * the ingredient document), so concurrent saves of recipes sharing an ingredient never pay for it twice,
 * and every later write is conditional on still holding that claim.
 * <p>
 * Calls run on the {@code nutrition} pool through {@link AiRequestQueueService#executeBounded} (model
 * selection, credits, retries, usage logging) and are billed to {@code app.nutrition.system-user-id}
 * (or the requesting admin). Each answer is plausibility-checked per ingredient
 * ({@link IngredientNutritionEstimate#validate()}); the rejected or missing ones get one corrective retry
 * together. An admin's {@link Source#MANUAL} values are never overwritten. Stored estimates publish one
 * {@link IngredientNutritionUpdatedEvent} so the recipes using them are recalculated.
 */
@Service
public class IngredientNutritionService {

    static final String CORRELATION_TYPE = "ingredient-nutrition";

    private static final Logger log = LoggerFactory.getLogger(IngredientNutritionService.class);

    public enum Outcome { QUEUED, ALREADY_AVAILABLE, IN_PROGRESS, MANUAL, NOT_FOUND, NO_USER }

    /** An ingredient this service has claimed, with the lease token every write must match. */
    record Claim(Long ingredientId, String token) {}

    /** The valid estimates of a batch call, and why the others were rejected. */
    record BatchResult(Map<Long, IngredientNutritionEstimate> valid, Map<Long, List<String>> errors) {}

    private final MongoTemplate mongoTemplate;
    private final IngredientNutritionPromptBuilder promptBuilder;
    private final AiRequestQueueService queueService;
    private final AiClientResolver clientResolver;
    private final AiJsonResponseSupport responseSupport;
    private final TaskPool nutritionTaskPool;
    private final ApplicationEventPublisher eventPublisher;
    private final Long systemUserId;
    private final String modelKey;
    private final int maxAttempts;
    private final int maxPerCall;
    private final long leaseMs;
    private final Clock clock;

    @Autowired
    public IngredientNutritionService(
            MongoTemplate mongoTemplate,
            IngredientNutritionPromptBuilder promptBuilder,
            AiRequestQueueService queueService,
            AiClientResolver clientResolver,
            AiJsonResponseSupport responseSupport,
            @Qualifier("nutritionTaskPool") TaskPool nutritionTaskPool,
            ApplicationEventPublisher eventPublisher,
            @Value("${app.nutrition.system-user-id:#{null}}") Long systemUserId,
            @Value("${app.nutrition.model-key:}") String modelKey,
            @Value("${app.nutrition.max-attempts:3}") int maxAttempts,
            @Value("${app.nutrition.max-per-call:20}") int maxPerCall,
            @Value("${app.jobs.stale-after-ms:900000}") long leaseMs) {
        this(mongoTemplate, promptBuilder, queueService, clientResolver, responseSupport, nutritionTaskPool,
                eventPublisher, systemUserId, modelKey, maxAttempts, maxPerCall, leaseMs, Clock.systemUTC());
    }

    IngredientNutritionService(
            MongoTemplate mongoTemplate,
            IngredientNutritionPromptBuilder promptBuilder,
            AiRequestQueueService queueService,
            AiClientResolver clientResolver,
            AiJsonResponseSupport responseSupport,
            TaskPool nutritionTaskPool,
            ApplicationEventPublisher eventPublisher,
            Long systemUserId,
            String modelKey,
            int maxAttempts,
            int maxPerCall,
            long leaseMs,
            Clock clock) {
        this.mongoTemplate = mongoTemplate;
        this.promptBuilder = promptBuilder;
        this.queueService = queueService;
        this.clientResolver = clientResolver;
        this.responseSupport = responseSupport;
        this.nutritionTaskPool = nutritionTaskPool;
        this.eventPublisher = eventPublisher;
        this.systemUserId = systemUserId;
        this.modelKey = StringUtils.hasText(modelKey) ? modelKey.trim() : null;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.maxPerCall = Math.max(1, maxPerCall);
        this.leaseMs = leaseMs;
        this.clock = clock;
    }

    /** The account background estimates are billed to; null disables automatic estimation. */
    public Long systemUserId() {
        return systemUserId;
    }

    /** A recipe needs nutrition for ingredients that have none: estimate them together, billed to the system user. */
    @EventListener
    public void onIngredientsMissing(IngredientNutritionMissingEvent event) {
        if (systemUserId == null || event.ingredientIds() == null || event.ingredientIds().isEmpty()) return;
        try {
            int queued = requestBatch(event.ingredientIds(), systemUserId);
            if (queued > 0) {
                log.info("event=ingredient_nutrition_recipe_batch recipeId={} missing={} queued={}",
                        event.recipeId(), event.ingredientIds().size(), queued);
            }
        } catch (RuntimeException e) {
            // Never fail the recipe save that triggered it; the next save or the retry sweep tries again.
            log.warn("event=ingredient_nutrition_recipe_batch_failed recipeId={} error={}", event.recipeId(), e.toString());
        }
    }

    /**
     * Claims every listed ingredient that still needs an estimate and queues them as batched AI calls.
     * Ingredients that have values, are being estimated, are manual or have used up their attempts are skipped.
     *
     * @return how many ingredients were queued
     */
    public int requestBatch(Collection<Long> ingredientIds, Long requestedBy) {
        Long userId = requestedBy != null ? requestedBy : systemUserId;
        if (userId == null || ingredientIds == null || ingredientIds.isEmpty()) return 0;
        Instant now = clock.instant();
        List<Claim> claims = new ArrayList<>();
        for (Ingredient ingredient : mongoTemplate.find(Query.query(where("_id").in(new LinkedHashSet<>(ingredientIds))), Ingredient.class)) {
            if (!StringUtils.hasText(ingredient.getName()) || !eligible(ingredient.getNutrition(), now, false)) continue;
            Claim claim = claim(ingredient, now, false);
            if (claim != null) claims.add(claim);
        }
        submit(claims, userId);
        return claims.size();
    }

    /**
     * Queues an estimate for one ingredient (an admin request).
     *
     * @param force re-estimate even a READY or repeatedly failed AI estimate (never a manual one)
     */
    public Outcome request(Long ingredientId, Long requestedBy, boolean force) {
        Long userId = requestedBy != null ? requestedBy : systemUserId;
        if (userId == null) return Outcome.NO_USER;
        Ingredient ingredient = mongoTemplate.findById(ingredientId, Ingredient.class);
        if (ingredient == null || !StringUtils.hasText(ingredient.getName())) return Outcome.NOT_FOUND;

        IngredientNutrition current = ingredient.getNutrition();
        Instant now = clock.instant();
        if (current != null && current.getSource() == Source.MANUAL) return Outcome.MANUAL;
        if (!eligible(current, now, force)) {
            return current != null && current.getStatus() == Status.PENDING ? Outcome.IN_PROGRESS : Outcome.ALREADY_AVAILABLE;
        }
        Claim claim = claim(ingredient, now, force);
        if (claim == null) return Outcome.IN_PROGRESS; // another request claimed it first
        submit(List.of(claim), userId);
        return Outcome.QUEUED;
    }

    /** Admin backfill: every ingredient with no values yet (or a failed/stalled try), up to {@code limit}, in batches. */
    public int requestMissing(Long requestedBy, int limit) {
        Query query = Query.query(new Criteria().orOperator(
                where("nutrition").exists(false),
                where("nutrition").is(null),
                retryable(clock.instant())));
        return requestMatching(query, requestedBy, limit);
    }

    /**
     * Retry sweep: ingredients whose last try failed (under the attempt limit) or stalled. Ingredients that
     * were never requested are left alone — they are estimated when a recipe first uses them.
     */
    public int requestRetries(Long requestedBy, int limit) {
        return requestMatching(Query.query(retryable(clock.instant())), requestedBy, limit);
    }

    private Criteria retryable(Instant now) {
        return new Criteria().orOperator(
                where("nutrition.status").is(Status.FAILED).and("nutrition.source").ne(Source.MANUAL)
                        .and("nutrition.attempts").lt(maxAttempts),
                where("nutrition.status").is(Status.PENDING).and("nutrition.claimedAt").lt(now.minusMillis(leaseMs)));
    }

    private int requestMatching(Query query, Long requestedBy, int limit) {
        query.fields().include("_id");
        query.limit(Math.max(1, limit));
        List<Long> ids = mongoTemplate.find(query, Ingredient.class).stream().map(Ingredient::getId).toList();
        return requestBatch(ids, requestedBy);
    }

    boolean eligible(IngredientNutrition current, Instant now, boolean force) {
        if (current == null || current.getStatus() == null) return true;
        if (current.getSource() == Source.MANUAL) return false;
        return switch (current.getStatus()) {
            case PENDING -> current.getClaimedAt() == null || current.getClaimedAt().isBefore(now.minusMillis(leaseMs));
            case FAILED -> force || current.getAttempts() < maxAttempts;
            case READY -> force;
        };
    }

    /** Atomically takes the ingredient over for one estimate; null when another request got there first. */
    private Claim claim(Ingredient ingredient, Instant now, boolean force) {
        IngredientNutrition current = ingredient.getNutrition();
        IngredientNutrition pending = new IngredientNutrition();
        pending.setSource(Source.AI);
        pending.setStatus(Status.PENDING);
        pending.setAttempts(force ? 1 : (current == null ? 0 : current.getAttempts()) + 1);
        pending.setClaimToken(UUID.randomUUID().toString());
        pending.setClaimedAt(now);
        Query owned = Query.query(where("_id").is(ingredient.getId())
                .and("nutrition.claimToken").is(current == null ? null : current.getClaimToken()));
        boolean claimed = mongoTemplate.updateFirst(owned, new Update().set("nutrition", pending), Ingredient.class)
                .getModifiedCount() > 0;
        return claimed ? new Claim(ingredient.getId(), pending.getClaimToken()) : null;
    }

    /** Queues the claimed ingredients as one task per {@link #maxPerCall} chunk. */
    private void submit(List<Claim> claims, Long userId) {
        for (int from = 0; from < claims.size(); from += maxPerCall) {
            List<Claim> chunk = List.copyOf(claims.subList(from, Math.min(claims.size(), from + maxPerCall)));
            String taskId = "ingredient-nutrition:" + chunk.stream().map(c -> String.valueOf(c.ingredientId())).collect(Collectors.joining(","));
            try {
                nutritionTaskPool.submit(new NamedTask<>(taskId, () -> {
                    estimateBatch(chunk, userId);
                    return null;
                }));
            } catch (RuntimeException e) {
                chunk.forEach(c -> markFailed(c, "Could not queue the estimate: " + e.getClass().getSimpleName()));
                throw e;
            }
            log.info("event=ingredient_nutrition_batch_queued userId={} ingredients={}", userId, chunk.size());
        }
    }

    /** Runs on the nutrition pool: one AI call (plus at most one retry) for the whole chunk. Never throws. */
    void estimateBatch(List<Claim> claims, Long userId) {
        Map<Long, String> tokens = claims.stream().collect(Collectors.toMap(Claim::ingredientId, Claim::token));
        // Drop ingredients re-claimed or deleted while this waited for a thread: don't pay for them.
        List<Ingredient> ingredients = mongoTemplate.find(Query.query(where("_id").in(tokens.keySet())), Ingredient.class).stream()
                .filter(i -> i.getNutrition() != null && tokens.get(i.getId()).equals(i.getNutrition().getClaimToken()))
                .toList();
        if (ingredients.isEmpty()) return;
        Map<Long, Ingredient> byId = ingredients.stream().collect(Collectors.toMap(Ingredient::getId, i -> i));

        try {
            String correlationId = "ingredients:" + byId.keySet().stream().map(String::valueOf).collect(Collectors.joining(","));
            AiRequestOutcome<BatchResult> outcome = queueService.executeBounded(
                    userId, AiCapability.TEXT_TO_TEXT, modelKey, null, CORRELATION_TYPE,
                    correlationId.length() > 200 ? correlationId.substring(0, 200) : correlationId,
                    selection -> runAttempts(ingredients, selection));
            BatchResult result = outcome.value();
            String model = outcome.selection().model().getKey();

            Set<Long> stored = new LinkedHashSet<>();
            for (Ingredient ingredient : ingredients) {
                Long id = ingredient.getId();
                Claim claim = new Claim(id, tokens.get(id));
                IngredientNutritionEstimate estimate = result.valid().get(id);
                if (estimate != null && writeOwned(claim, ready(estimate, model, ingredient.getNutrition()))) {
                    stored.add(id);
                } else if (estimate == null) {
                    markFailed(claim, "Implausible estimate: " + String.join("; ",
                            result.errors().getOrDefault(id, List.of("missing from the answer"))));
                }
            }
            log.info("event=ingredient_nutrition_batch_done modelKey={} requested={} stored={} failed={}",
                    model, ingredients.size(), stored.size(), ingredients.size() - stored.size());
            if (!stored.isEmpty()) eventPublisher.publishEvent(new IngredientNutritionUpdatedEvent(stored));
        } catch (Exception e) {
            ingredients.forEach(i -> markFailed(new Claim(i.getId(), tokens.get(i.getId())), describe(e)));
            log.warn("event=ingredient_nutrition_batch_failed ingredients={} error={}", ingredients.size(), describe(e));
        }
    }

    private IngredientNutrition ready(IngredientNutritionEstimate estimate, String model, IngredientNutrition pending) {
        IngredientNutrition ready = new IngredientNutrition();
        ready.setKcal(round(estimate.kcal()));
        ready.setProteinG(round(estimate.proteinG()));
        ready.setCarbsG(round(estimate.carbsG()));
        ready.setFatG(round(estimate.fatG()));
        ready.setFiberG(round(estimate.fiberG()));
        ready.setSodiumMg(round(estimate.sodiumMg()));
        ready.setConfidence(estimate.clampedConfidence());
        ready.setSource(Source.AI);
        ready.setModel(model);
        ready.setGeneratedAt(clock.instant());
        ready.setStatus(Status.READY);
        ready.setAttempts(pending.getAttempts());
        ready.setClaimToken(pending.getClaimToken());
        ready.setClaimedAt(pending.getClaimedAt());
        return ready;
    }

    /** First call for every ingredient; one retry for just the ones that were missing or implausible. */
    BatchResult runAttempts(List<Ingredient> ingredients, ModelSelectionOutcome selection) {
        AiClient client = clientResolver.resolveTextClient(selection.model());
        String modelId = selection.model().getProviderModelId();

        BatchResult first = attempt(client, modelId, ingredients, promptBuilder.userPrompt(ingredients), "INGREDIENT_NUTRITION");
        List<Ingredient> rejected = ingredients.stream().filter(i -> !first.valid().containsKey(i.getId())).toList();
        if (rejected.isEmpty()) return first;

        BatchResult second = attempt(client, modelId, rejected,
                promptBuilder.retryPrompt(rejected, first.errors()), "INGREDIENT_NUTRITION_RETRY");
        Map<Long, IngredientNutritionEstimate> valid = new LinkedHashMap<>(first.valid());
        valid.putAll(second.valid());
        Map<Long, List<String>> errors = new LinkedHashMap<>(second.errors());
        return new BatchResult(valid, errors);
    }

    private BatchResult attempt(AiClient client, String modelId, List<Ingredient> ingredients, String userPrompt, String operation) {
        AiRequest request = AiRequest.builder()
                .model(modelId)
                .systemPrompt(promptBuilder.systemPrompt())
                .cacheSystemPrompt(true)
                .userPrompt(userPrompt)
                .temperature(0.1)
                .maxTokens(200 + 120 * ingredients.size())
                .responseFormat("json_object")
                .responseSchema(IngredientNutritionEstimate.jsonSchema())
                .responseSchemaName(IngredientNutritionEstimate.SCHEMA_NAME)
                .operation(operation)
                .build();
        long start = System.nanoTime();
        AiResponse response = client.chat(request);
        long durationMs = (System.nanoTime() - start) / 1_000_000L;
        String content = response == null ? null : response.getContent();

        BatchResult result = evaluate(ingredients, content);
        List<String> allErrors = result.errors().entrySet().stream()
                .map(e -> "id " + e.getKey() + ": " + String.join("; ", e.getValue())).toList();
        responseSupport.persistAIResponse(CORRELATION_TYPE, userPrompt, response, allErrors.isEmpty(), durationMs, allErrors);
        return result;
    }

    /** Matches the answer's entries to the requested ingredients by id and validates each one. */
    BatchResult evaluate(List<Ingredient> ingredients, String content) {
        Map<Long, IngredientNutritionEstimate> valid = new LinkedHashMap<>();
        Map<Long, List<String>> errors = new LinkedHashMap<>();
        Map<Long, IngredientNutritionEstimate> answered = new LinkedHashMap<>();
        if (!StringUtils.hasText(content)) {
            ingredients.forEach(i -> errors.put(i.getId(), List.of("the answer was empty")));
            return new BatchResult(valid, errors);
        }
        try {
            IngredientNutritionEstimate.Batch batch = responseSupport.readValue(content, IngredientNutritionEstimate.Batch.class);
            if (batch.ingredients() != null) {
                for (IngredientNutritionEstimate estimate : batch.ingredients()) {
                    if (estimate != null && estimate.id() != null) answered.putIfAbsent(estimate.id(), estimate);
                }
            }
        } catch (Exception e) {
            ingredients.forEach(i -> errors.put(i.getId(), List.of("the answer wasn't valid JSON")));
            return new BatchResult(valid, errors);
        }
        for (Ingredient ingredient : ingredients) {
            IngredientNutritionEstimate estimate = answered.get(ingredient.getId());
            if (estimate == null) {
                errors.put(ingredient.getId(), List.of("missing from the answer"));
                continue;
            }
            List<String> problems = estimate.validate();
            if (problems.isEmpty()) valid.put(ingredient.getId(), estimate);
            else errors.put(ingredient.getId(), problems);
        }
        return new BatchResult(valid, errors);
    }

    private void markFailed(Claim claim, String reason) {
        Query owned = Query.query(where("_id").is(claim.ingredientId()).and("nutrition.claimToken").is(claim.token()));
        mongoTemplate.updateFirst(owned, new Update()
                .set("nutrition.status", Status.FAILED)
                .set("nutrition.failureReason", reason.length() > 500 ? reason.substring(0, 500) : reason), Ingredient.class);
    }

    private boolean writeOwned(Claim claim, IngredientNutrition value) {
        Query owned = Query.query(where("_id").is(claim.ingredientId()).and("nutrition.claimToken").is(claim.token()));
        return mongoTemplate.updateFirst(owned, new Update().set("nutrition", value), Ingredient.class).getModifiedCount() > 0;
    }

    private static Double round(Double value) {
        return value == null ? null : Math.round(value * 100d) / 100d;
    }

    private static String describe(Exception e) {
        String message = e.getMessage();
        String text = StringUtils.hasText(message) ? e.getClass().getSimpleName() + ": " + message : e.getClass().getSimpleName();
        return text.length() > 500 ? text.substring(0, 500) : text;
    }
}
