package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Status;
import com.processVisualisation.virtualKitchen.ai.recipe.BulkAiRun;
import com.processVisualisation.virtualKitchen.ai.recipe.RecipeProcessAiException;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.GeneratedRecipeApplier;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowResponseDTO.TaskDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType;
import com.processVisualisation.virtualKitchen.common.logging.FailureLogger;
import com.processVisualisation.virtualKitchen.common.logging.LogScope;
import com.processVisualisation.virtualKitchen.common.logging.MdcKeys;
import com.processVisualisation.virtualKitchen.common.web.UserFacingErrors;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import com.processVisualisation.virtualKitchen.recipe.validation.ProcessValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Moves the starter run that is going on forward, one look every few seconds: it starts waiting dishes, saves and
 * approves the steps AI wrote, has a failed part tried once more, and publishes what passes the checks. It holds no
 * thread while AI works, and everything it knows is in {@link StarterRecipeRun}, so a run goes on after a restart.
 * <p>
 * Only one server moves a run on at a time ({@link StarterRecipeRunStore#claimActive}).
 */
@Component
@ConditionalOnProperty(prefix = "app.starter-recipes", name = "enabled", havingValue = "true", matchIfMissing = true)
public class StarterRecipeRunner {

    /** This server process: work started by another one was cut off by a restart. */
    static final String SERVER_ID = UUID.randomUUID().toString();

    static final String NO_CREDITS = "Not enough credits for the next recipe.";
    /** Who saves the generated steps, where an open page gives its page id. */
    private static final String CLAIMANT = "starter-run";
    private static final Duration LEASE = Duration.ofSeconds(30);
    private static final Duration RENEW_AFTER = Duration.ofSeconds(10);
    /** Longer than anything waits in a queue (config/jobs.properties): the work behind it was lost. */
    static final Duration STAGE_LIMIT = Duration.ofHours(4);

    private static final Logger log = LoggerFactory.getLogger(StarterRecipeRunner.class);

    private final StarterRecipeRunStore store;
    private final StarterRecipeWriter writer;
    private final StarterRecipeChecks checks;
    private final StarterRecipeCredits credits;
    private final StarterRecipeProperties properties;
    private final RecipeAiWorkflowService workflows;
    private final GeneratedRecipeApplier applier;
    private final RecipeTemplateService recipes;
    private final RecipeTemplateRepository recipeRepository;

    public StarterRecipeRunner(StarterRecipeRunStore store, StarterRecipeWriter writer, StarterRecipeChecks checks,
                               StarterRecipeCredits credits, StarterRecipeProperties properties,
                               RecipeAiWorkflowService workflows, GeneratedRecipeApplier applier,
                               RecipeTemplateService recipes, RecipeTemplateRepository recipeRepository) {
        this.store = store;
        this.writer = writer;
        this.checks = checks;
        this.credits = credits;
        this.properties = properties;
        this.workflows = workflows;
        this.applier = applier;
        this.recipes = recipes;
        this.recipeRepository = recipeRepository;
    }

    @Scheduled(fixedDelayString = "${app.starter-recipes.tick-ms:5000}", initialDelayString = "${app.starter-recipes.tick-ms:5000}")
    public void tick() {
        try (LogScope ignored = LogScope.with(MdcKeys.AREA, "system", MdcKeys.ACTION, "scheduled.starter_recipes")) {
            store.claimActive(SERVER_ID, LEASE).ifPresent(this::moveOn);
        } catch (RuntimeException e) {
            // The run is stored as it was: the next look goes on from there.
            log.warn("event=starter_run_look_failed error={}", e.toString());
        }
    }

    private void moveOn(StarterRecipeRun run) {
        Claim claim = new Claim(run.getId());
        try (BulkAiRun.Scope ignored = BulkAiRun.open(run.getId())) {
            Set<Long> atWork = store.recipesAtWork(run.getDishes().stream()
                    .filter(dish -> dish.getStatus() == DishStatus.STEPS || dish.getStatus() == DishStatus.MEDIA)
                    .map(Dish::getRecipeId).filter(Objects::nonNull).collect(Collectors.toSet()));
            for (Dish dish : run.getDishes()) {
                if (!dish.getStatus().isInProgress()) continue;
                if (!claim.hold()) return;
                if (dish.getStatus() == DishStatus.WRITING) resumeWriting(run, dish);
                else if (!atWork.contains(dish.getRecipeId()) || isStuck(dish)) follow(run, dish);
            }
            startWaiting(run, claim);
        }
        if (store.closeIfDone(run.getId())) {
            log.info("event=starter_run_closed runId={} published={} needsLook={} failed={}", run.getId(),
                    run.count(DishStatus.PUBLISHED), run.count(DishStatus.NEEDS_LOOK), run.count(DishStatus.FAILED));
        }
    }

    // --- starting ------------------------------------------------------------------------------

    private void startWaiting(StarterRecipeRun run, Claim claim) {
        if (run.getStatus() != Status.RUNNING) return;
        Instant now = Instant.now();
        List<Dish> waiting = run.getDishes().stream().filter(dish -> dish.canStart(now)).toList();
        if (waiting.isEmpty()) return;

        // Recipes in progress still have most of their credits to spend.
        long inProgress = run.inProgress();
        long affordable = credits.prices(run.getStartedBy()).affordableRecipes() - inProgress;
        if (affordable <= 0 && inProgress == 0) {
            if (store.changeStatus(run.getId(), List.of(Status.RUNNING), Status.PAUSED, NO_CREDITS)) {
                log.info("event=starter_run_paused runId={} reason=credits waiting={}", run.getId(), waiting.size());
            }
            return;
        }
        long room = Math.min(properties.getAtOnce() - inProgress, affordable);
        // The run was read a while ago; the admin may have stopped it since.
        if (room <= 0 || !store.isRunning(run.getId())) return;
        for (Dish dish : waiting.stream().limit(room).toList()) {
            if (!claim.hold()) return;
            write(run, dish);
        }
    }

    private void write(StarterRecipeRun run, Dish dish) {
        dish.moveTo(DishStatus.WRITING, Instant.now());
        store.saveDish(run.getId(), dish);
        writer.submit(run, dish);
    }

    /** After a restart nobody is writing the dish any more. */
    private void resumeWriting(StarterRecipeRun run, Dish dish) {
        if (writer.isWriting(dish.getDishId())) return;
        // The writer may have finished since the run was read: it saves the dish before it lets go of it.
        store.find(run.getId()).stream().flatMap(now -> now.getDishes().stream())
                .filter(now -> now.getDishId().equals(dish.getDishId()) && now.getStatus() == DishStatus.WRITING)
                .findFirst().ifPresent(now -> writer.submit(run, now));
    }

    // --- following -----------------------------------------------------------------------------

    private void follow(StarterRecipeRun run, Dish dish) {
        try {
            if (isStuck(dish)) {
                fail(run, dish, "It took too long.");
                return;
            }
            RecipeAiWorkflowResponseDTO workflow = workflows.getStatus(run.getStartedBy(), dish.getRecipeId(), dish.getWorkflowId());
            switch (workflow.getStatus()) {
                case CREATED, GENERATING_PROCESS -> enter(run, dish, DishStatus.STEPS);
                case WAITING_FOR_APPROVAL -> saveAndApprove(run, dish, workflow);
                case RUNNING_DOWNSTREAM_TASKS -> enter(run, dish, DishStatus.MEDIA);
                case COMPLETED -> publish(run, dish, workflow);
                case FAILED, PARTIALLY_COMPLETED -> tryAgain(run, dish, workflow);
                case CANCELLED -> {
                    dish.setWorkflowId(null);
                    fail(run, dish, "Its AI run was discarded.");
                }
            }
        } catch (NoSuchElementException e) {
            dish.setRecipeId(null);
            dish.setWorkflowId(null);
            fail(run, dish, "The recipe was deleted.");
        } catch (RuntimeException e) {
            if (StarterFailures.isTemporary(e)) {
                log.info("event=starter_dish_postponed runId={} dishId={} reason={}", run.getId(), dish.getDishId(), e.getMessage());
                return;
            }
            FailureLogger.logFailure(log, "starter_dish_failed", e, "runId=" + run.getId() + " dishId=" + dish.getDishId());
            fail(run, dish, StarterFailures.reason(e));
        }
    }

    /** What "Looks good" is for a recipe somebody makes: the generated steps are saved and approved as they are. */
    private void saveAndApprove(StarterRecipeRun run, Dish dish, RecipeAiWorkflowResponseDTO workflow) {
        Long owner = run.getStartedBy();
        String problem;
        try {
            if (!workflow.isGenerationApplied() && !applier.apply(owner, dish.getRecipeId(), workflow.getGenerationJobId(), CLAIMANT)) {
                return; // The admin has the recipe open, and that page is saving the steps.
            }
            problem = checks.stepsProblem(dish.getRecipeId());
        } catch (RecipeProcessAiException | ProcessValidationException e) {
            problem = StarterFailures.reason(e);
        }
        if (problem != null) {
            log.info("event=starter_dish_steps_rejected runId={} dishId={} retried={} problem={}", run.getId(), dish.getDishId(),
                    dish.isRetried(), problem);
            if (dish.isRetried()) fail(run, dish, problem);
            else writeAgain(run, dish);
            return;
        }
        RecipeTemplate recipe = recipeRepository.findById(dish.getRecipeId()).orElseThrow();
        workflows.approve(owner, dish.getRecipeId(), dish.getWorkflowId(),
                recipe.getProcessRevision() == null ? 0L : recipe.getProcessRevision());
        dish.setStartedOn(SERVER_ID);
        enter(run, dish, DishStatus.MEDIA);
    }

    /** Steps that can't be used are not worth repairing: the recipe starts over from a new text. */
    private void writeAgain(StarterRecipeRun run, Dish dish) {
        workflows.discard(run.getStartedBy(), dish.getRecipeId(), dish.getWorkflowId());
        dish.setRetried(true);
        dish.setWorkflowId(null);
        write(run, dish);
    }

    /** Has the failed parts made once more. A restart cut the work off: that doesn't use the retry up. */
    private void tryAgain(StarterRecipeRun run, Dish dish, RecipeAiWorkflowResponseDTO workflow) {
        List<TaskDTO> failed = workflow.getTasks().stream().filter(task -> task.getStatus() == RecipeAiTaskStatus.FAILED).toList();
        boolean interrupted = !SERVER_ID.equals(dish.getStartedOn());
        if (failed.isEmpty() || (dish.isRetried() && !interrupted) || failed.stream().noneMatch(TaskDTO::isRetryable)) {
            giveUp(run, dish, failed);
            return;
        }
        Instant now = Instant.now();
        if (failed.stream().anyMatch(task -> task.getRetryAfter() != null && task.getRetryAfter().isAfter(now))) return;

        for (TaskDTO task : failed) {
            if (task.isRetryable()) {
                workflows.retryTask(run.getStartedBy(), dish.getRecipeId(), dish.getWorkflowId(), task.getType());
            }
        }
        log.info("event=starter_dish_retried runId={} dishId={} interrupted={} tasks={}", run.getId(), dish.getDishId(), interrupted,
                failed.stream().map(TaskDTO::getType).toList());
        if (!interrupted) dish.setRetried(true);
        dish.setStartedOn(SERVER_ID);
        dish.moveTo(failed.stream().anyMatch(task -> task.getType() == RecipeAiTaskType.PROCESS) ? DishStatus.STEPS : DishStatus.MEDIA, now);
        store.saveDish(run.getId(), dish);
    }

    private void giveUp(StarterRecipeRun run, Dish dish, List<TaskDTO> failed) {
        String problem = failed.stream().map(StarterRecipeRunner::describe).collect(Collectors.joining(" "));
        if (failed.isEmpty() || failed.stream().anyMatch(task -> task.getType() == RecipeAiTaskType.PROCESS)) {
            fail(run, dish, problem.isEmpty() ? UserFacingErrors.GENERIC : problem);
            return;
        }
        // The recipe can be cooked, but isn't complete.
        dish.setRetryable(true);
        end(run, dish, DishStatus.NEEDS_LOOK, problem);
    }

    private static String describe(TaskDTO task) {
        String reason = UserFacingErrors.forJob(task.getErrorMessage());
        String detail = reason == null || reason.isBlank() ? "" : " " + reason;
        return switch (task.getType()) {
            case PROCESS -> "The steps could not be made." + detail;
            case VISUALS -> "The pictures could not be made." + detail;
            case NARRATION -> task.getFailed() + " of " + task.getTotal() + " steps have no voice." + detail;
        };
    }

    private void publish(StarterRecipeRun run, Dish dish, RecipeAiWorkflowResponseDTO workflow) {
        String problem = checks.publishProblem(run.getStartedBy(), dish, workflow.getGenerationJobId());
        if (problem != null) {
            dish.setRetryable(false);
            end(run, dish, DishStatus.NEEDS_LOOK, problem);
            return;
        }
        recipes.updateVisibility(dish.getRecipeId(), run.getStartedBy(), Visibility.PUBLIC);
        dish.setRetryable(false);
        end(run, dish, DishStatus.PUBLISHED, null);
    }

    private void fail(StarterRecipeRun run, Dish dish, String problem) {
        dish.setRetryable(true);
        end(run, dish, DishStatus.FAILED, problem);
    }

    private void end(StarterRecipeRun run, Dish dish, DishStatus status, String problem) {
        dish.setProblem(problem);
        dish.moveTo(status, Instant.now());
        store.saveDish(run.getId(), dish);
        log.info("event=starter_dish_done runId={} dishId={} recipeId={} status={} problem={}", run.getId(), dish.getDishId(),
                dish.getRecipeId(), status, problem);
    }

    private void enter(StarterRecipeRun run, Dish dish, DishStatus status) {
        if (dish.getStatus() == status) return;
        dish.moveTo(status, Instant.now());
        store.saveDish(run.getId(), dish);
    }

    private static boolean isStuck(Dish dish) {
        Instant entered = dish.enteredStatusAt();
        return entered != null && entered.isBefore(Instant.now().minus(STAGE_LIMIT));
    }

    /** This server's claim on the run, renewed while a long look goes on. */
    private final class Claim {
        private final String runId;
        private Instant renewedAt = Instant.now();

        Claim(String runId) {
            this.runId = runId;
        }

        /** @return false when another server has taken over */
        boolean hold() {
            Instant now = Instant.now();
            if (renewedAt.plus(RENEW_AFTER).isAfter(now)) return true;
            renewedAt = now;
            return store.renew(runId, SERVER_ID, LEASE);
        }
    }
}
