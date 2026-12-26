package com.processVisualisation.virtualKitchen.recipe.nutrition;

import com.processVisualisation.virtualKitchen.common.concurrent.NamedTask;
import com.processVisualisation.virtualKitchen.common.concurrent.TaskPool;
import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipeorder.service.RecipeRequirementCalculator;
import com.processVisualisation.virtualKitchen.store.catalog.IngredientNutritionMissingEvent;
import com.processVisualisation.virtualKitchen.store.catalog.IngredientNutritionUpdatedEvent;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Keeps each recipe's {@link RecipeTemplate#getDerivedNutrition() derived nutrition} current.
 * <p>
 * Recomputing is a pure calculation over the recipe's processes and the catalog (no AI). It runs whenever the
 * recipe's processes or servings change, in the background on a pool of its own unless the caller answers with the
 * result. When an ingredient's nutrition
 * arrives from the background estimator, every recipe that uses it is recomputed on the nutrition pool.
 * The result is written with a targeted {@code $set}, never a whole-document save, so it can't race the
 * editor's saves of the rest of the recipe.
 */
@Service
public class RecipeNutritionService {

    private static final Logger log = LoggerFactory.getLogger(RecipeNutritionService.class);

    static final String INGREDIENT_ID_PATH = "nodes.data.step.actionOn.ingredients.ingredientId";

    private static final Pattern PLAIN_WATER_NAME = Pattern.compile(
            "^\\s*(" + String.join("|", RecipeNutritionCalculator.PLAIN_WATER) + ")\\s*$", Pattern.CASE_INSENSITIVE);

    private final MongoTemplate mongoTemplate;
    private final ProcessRepository processRepository;
    private final IngredientRepository ingredientRepository;
    private final RecipeNutritionCalculator calculator;
    private final TaskPool nutritionTaskPool;
    /** Recalculations after a save: never behind the AI estimates, which can hold the nutrition pool for a while. */
    private final TaskPool recalculationTaskPool;
    private final ApplicationEventPublisher eventPublisher;
    private final boolean backfillOnStartup;
    private final Clock clock;
    /** Recipes waiting for their recalculation; further saves meanwhile are covered by the one that is waiting. */
    private final Set<Long> waiting = ConcurrentHashMap.newKeySet();

    public RecipeNutritionService(MongoTemplate mongoTemplate,
                                  ProcessRepository processRepository,
                                  IngredientRepository ingredientRepository,
                                  UnitConversionService conversions,
                                  @Qualifier("nutritionTaskPool") TaskPool nutritionTaskPool,
                                  @Qualifier("recipeNutritionTaskPool") TaskPool recalculationTaskPool,
                                  ApplicationEventPublisher eventPublisher,
                                  @Value("${app.nutrition.recipe-backfill-on-startup:true}") boolean backfillOnStartup) {
        this.mongoTemplate = mongoTemplate;
        this.processRepository = processRepository;
        this.ingredientRepository = ingredientRepository;
        this.calculator = new RecipeNutritionCalculator(conversions);
        this.nutritionTaskPool = nutritionTaskPool;
        this.recalculationTaskPool = recalculationTaskPool;
        this.eventPublisher = eventPublisher;
        this.backfillOnStartup = backfillOnStartup;
        this.clock = Clock.systemUTC();
    }

    /** Recalculates and stores one recipe's derived nutrition; returns null if the recipe is gone. */
    public DerivedNutrition recompute(Long recipeId) {
        Query recipeQuery = Query.query(where("_id").is(recipeId));
        recipeQuery.fields().include("nutrition.servings");
        RecipeTemplate recipe = mongoTemplate.findOne(recipeQuery, RecipeTemplate.class);
        if (recipe == null) return null;

        List<Process> processes = processRepository.findByRecipeId(recipeId);
        Set<Long> ids = RecipeRequirementCalculator.referencedIngredientIds(processes);
        Map<Long, Ingredient> ingredients = ids.isEmpty() ? Map.of()
                : ingredientRepository.findAllById(ids).stream().collect(Collectors.toMap(Ingredient::getId, Function.identity()));
        Integer servings = recipe.getNutrition() == null ? null : recipe.getNutrition().getServings();

        DerivedNutrition derived = calculator.calculate(processes, ingredients, servings, clock.instant());
        mongoTemplate.updateFirst(recipeQuery, new Update().set("derivedNutrition", derived), RecipeTemplate.class);
        log.debug("event=recipe_nutrition_recomputed recipeId={} lines={} counted={} complete={}",
                recipeId, derived.getTotalLines(), derived.getCountedLines(), derived.isComplete());

        // Ingredients with values are reused as they are; the ones still without get estimated together.
        Set<Long> missing = ingredients.values().stream()
                .filter(ingredient -> !RecipeNutritionCalculator.isPlainWater(ingredient))
                .filter(ingredient -> ingredient.getNutrition() == null || !ingredient.getNutrition().isReady())
                .map(Ingredient::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!missing.isEmpty()) eventPublisher.publishEvent(new IngredientNutritionMissingEvent(recipeId, missing));
        return derived;
    }

    @EventListener
    public void onInputsChanged(RecipeNutritionInputsChangedEvent event) {
        if (event.now()) {
            recomputeQuietly(event.recipeId());
            return;
        }
        if (!waiting.add(event.recipeId())) return;
        recalculationTaskPool.submit(new NamedTask<>("recipe-nutrition:" + event.recipeId(), () -> {
            // Before reading: a save that lands from here on needs a recalculation of its own.
            waiting.remove(event.recipeId());
            recomputeQuietly(event.recipeId());
            return null;
        }));
    }

    private void recomputeQuietly(Long recipeId) {
        try {
            recompute(recipeId);
        } catch (RuntimeException e) {
            // Never fail the user's save over derived data; the next save or ingredient update retries.
            log.warn("event=recipe_nutrition_recompute_failed recipeId={} error={}", recipeId, e.toString());
        }
    }

    /** Recomputes every recipe whose steps use any of the ingredients (ids are stored as strings in the step data). */
    @EventListener
    public void onIngredientNutritionUpdated(IngredientNutritionUpdatedEvent event) {
        if (event.ingredientIds() == null || event.ingredientIds().isEmpty()) return;
        List<String> asText = event.ingredientIds().stream().map(String::valueOf).toList();
        Query query = Query.query(new Criteria().orOperator(
                where(INGREDIENT_ID_PATH).in(asText),
                where(INGREDIENT_ID_PATH).in(event.ingredientIds())));
        query.fields().include("recipeId");
        Set<Long> recipeIds = mongoTemplate.find(query, Process.class).stream()
                .map(Process::getRecipeId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (recipeIds.isEmpty()) return;
        nutritionTaskPool.submit(new NamedTask<>("recipe-nutrition:ingredients-" + event.ingredientIds().size(), () -> {
            recomputeAll(recipeIds);
            return null;
        }));
    }

    /**
     * Fills in derived nutrition for recipes saved before it existed, and recalculates recipes still waiting
     * on ingredient estimates (which re-requests any that a restart interrupted) and those calculated before
     * plain water counted as zero. A failure is only logged: an exception in a startup listener would shut the
     * application down.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (!backfillOnStartup) return;
        try {
            backfill();
        } catch (RuntimeException e) {
            log.warn("event=recipe_nutrition_backfill_failed error={}", e.toString());
        }
    }

    private void backfill() {
        Query missing = Query.query(new Criteria().orOperator(
                where("derivedNutrition").exists(false),
                where("derivedNutrition.complete").is(false),
                where("derivedNutrition.skipped").elemMatch(where("name").regex(PLAIN_WATER_NAME)
                        .and("reason").is(DerivedNutrition.SkipReason.NUTRITION_UNAVAILABLE.name()))));
        missing.fields().include("_id");
        List<Long> recipeIds = mongoTemplate.find(missing, RecipeTemplate.class).stream().map(RecipeTemplate::getId).toList();
        if (recipeIds.isEmpty()) return;
        log.info("event=recipe_nutrition_backfill_started recipes={}", recipeIds.size());
        nutritionTaskPool.submit(new NamedTask<>("recipe-nutrition:backfill", () -> {
            recomputeAll(recipeIds);
            return null;
        }));
    }

    private void recomputeAll(Iterable<Long> recipeIds) {
        int done = 0;
        for (Long recipeId : recipeIds) {
            try {
                recompute(recipeId);
                done++;
            } catch (RuntimeException e) {
                log.warn("event=recipe_nutrition_recompute_failed recipeId={} error={}", recipeId, e.toString());
            }
        }
        log.info("event=recipe_nutrition_batch_recomputed recipes={}", done);
    }
}
