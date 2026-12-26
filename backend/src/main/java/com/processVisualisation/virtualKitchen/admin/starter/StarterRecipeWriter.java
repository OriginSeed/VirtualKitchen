package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.ai.assistant.RecipeDraftText;
import com.processVisualisation.virtualKitchen.ai.assistant.RecipeDraftWriter;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.ai.recipe.BulkAiRun;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiTaskSelectionDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowCreateRequestDTO;
import com.processVisualisation.virtualKitchen.common.concurrent.NamedTask;
import com.processVisualisation.virtualKitchen.common.concurrent.TaskPool;
import com.processVisualisation.virtualKitchen.common.logging.FailureLogger;
import com.processVisualisation.virtualKitchen.recipe.dto.NutritionInfoDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeTemplateRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The first stage of a dish: AI writes the recipe text, and the private recipe with its normal AI workflow is created
 * from it. It runs on its own few threads, because it waits for the answer. Until it is done, only it changes the dish.
 */
@Component
public class StarterRecipeWriter {

    private static final Logger log = LoggerFactory.getLogger(StarterRecipeWriter.class);

    private final RecipeDraftWriter drafts;
    private final RecipeTemplateService recipes;
    private final RecipeAiWorkflowService workflows;
    private final StarterRecipeRunStore store;
    private final TaskPool pool;

    /** Over an hour of waiting in all ({@link Dish#postpone}); after that the admin decides. */
    static final int MAX_POSTPONED = 20;

    private final Set<String> writing = ConcurrentHashMap.newKeySet();

    public StarterRecipeWriter(RecipeDraftWriter drafts, RecipeTemplateService recipes, RecipeAiWorkflowService workflows,
                               StarterRecipeRunStore store, @Qualifier("starterWritingTaskPool") TaskPool pool) {
        this.drafts = drafts;
        this.recipes = recipes;
        this.workflows = workflows;
        this.store = store;
        this.pool = pool;
    }

    /** Whether this server is writing the dish or has it queued; false after a restart. */
    public boolean isWriting(String dishId) {
        return writing.contains(dishId);
    }

    /** Queues a dish whose status is {@link DishStatus#WRITING}. The caller no longer changes it afterwards. */
    public void submit(StarterRecipeRun run, Dish dish) {
        if (!writing.add(dish.getDishId())) return;
        try {
            pool.submit(new NamedTask<>("starter-writing:" + dish.getDishId(), () -> {
                try {
                    write(run, dish);
                } finally {
                    writing.remove(dish.getDishId());
                }
                return null;
            }));
        } catch (RuntimeException e) {
            writing.remove(dish.getDishId());
            throw e;
        }
    }

    private void write(StarterRecipeRun run, Dish dish) {
        try (BulkAiRun.Scope ignored = BulkAiRun.open(run.getId())) {
            while (!attempt(run, dish)) {
                dish.setRetried(true);
            }
        }
    }

    /** @return false when it failed and may be tried once more */
    private boolean attempt(StarterRecipeRun run, Dish dish) {
        try {
            dish.setWorkflowId(start(run, dish));
            dish.setStartedOn(StarterRecipeRunner.SERVER_ID);
            dish.setProblem(null);
            dish.moveTo(DishStatus.STEPS, Instant.now());
        } catch (RuntimeException e) {
            if (StarterFailures.isTemporary(e) && dish.getPostponed() < MAX_POSTPONED) {
                log.info("event=starter_dish_postponed runId={} dishId={} reason={}", run.getId(), dish.getDishId(), e.getMessage());
                dish.postpone(Instant.now());
            } else {
                FailureLogger.logFailure(log, "starter_dish_writing_failed", e, "runId=" + run.getId() + " dishId=" + dish.getDishId());
                if (!dish.isRetried() && !StarterFailures.isTemporary(e)) return false;
                dish.setProblem(StarterFailures.reason(e));
                dish.setRetryable(true);
                dish.moveTo(DishStatus.FAILED, Instant.now());
            }
        }
        store.saveDish(run.getId(), dish);
        return true;
    }

    /** @return the id of the recipe's workflow */
    private String start(StarterRecipeRun run, Dish dish) {
        Long owner = run.getStartedBy();
        AssistantThread.RecipeDraft draft = drafts.write(owner, request(run, dish),
                "starter-" + dish.getDishId() + "-" + UUID.randomUUID(), dish.getDishId());

        RecipeTemplateRequestDTO recipe = new RecipeTemplateRequestDTO();
        recipe.setName(dish.getName());
        recipe.setDescription(description(run, dish, draft));
        recipe.setCreatedBy(owner);
        // The same dish asked for again, after an interruption or a retry, is the same recipe.
        recipe.setClientRequestId("starter-" + dish.getDishId());
        dish.setRecipeId(recipes.create(recipe).getId());
        store.saveDish(run.getId(), dish);

        if (draft.servings() != null) {
            NutritionInfoDTO servings = new NutritionInfoDTO();
            servings.setServings(draft.servings());
            recipes.updateNutrition(dish.getRecipeId(), owner, servings);
        }
        return workflows.create(owner, dish.getRecipeId(), new RecipeAiWorkflowCreateRequestDTO(
                new RecipeAiTaskSelectionDTO(List.of(), true), RecipeDraftText.render(draft))).getWorkflowId();
    }

    private static String request(StarterRecipeRun run, Dish dish) {
        return "Write the whole recipe for \"" + dish.getName() + "\", a dish from " + place(run, dish)
                + (StringUtils.hasText(dish.getDescription()) ? " (" + dish.getDescription() + ")" : "") + "."
                + "\nMake it the way it is traditionally cooked at home there, for 4 people, in English and with metric amounts."
                + (StringUtils.hasText(run.getWishes()) ? "\nKeep to this wish: " + run.getWishes() : "");
    }

    /** Names the place, so that a search for it finds the recipe. */
    static String description(StarterRecipeRun run, Dish dish, AssistantThread.RecipeDraft draft) {
        String text = StringUtils.hasText(draft.description()) ? draft.description() : dish.getDescription();
        String origin = "From " + place(run, dish) + ".";
        return StringUtils.hasText(text) ? text.strip() + " " + origin : origin;
    }

    private static String place(StarterRecipeRun run, Dish dish) {
        return Stream.of(dish.getRegion(), run.getCountry()).filter(StringUtils::hasText).distinct().collect(Collectors.joining(", "));
    }
}
