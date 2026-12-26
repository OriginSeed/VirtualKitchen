package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Status;
import com.processVisualisation.virtualKitchen.ai.recipe.AiJobAdmission;
import com.processVisualisation.virtualKitchen.ai.recipe.BulkAiRun;
import com.processVisualisation.virtualKitchen.ai.recipe.RecipeProcessAiException;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.GeneratedRecipeApplier;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowResponseDTO.TaskDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflowStatus;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** {@link StarterRecipeRunner}: every move of a dish between two looks, with the services behind it mocked. */
class StarterRecipeRunnerTest {

    private static final Long ADMIN = 7L;
    private static final Long RECIPE = 70L;
    private static final String BEFORE_RESTART = "another process";

    /** Keeps the run in memory, and writes as the real one does: only the part that is saved. */
    private static class MemoryStore extends StarterRecipeRunStore {
        private StarterRecipeRun run;
        private Set<Long> atWork = Set.of();
        private boolean claimable = true;
        private final List<Status> statusChanges = new ArrayList<>();

        MemoryStore() {
            super(null);
        }

        @Override
        public Optional<StarterRecipeRun> claimActive(String owner, Duration lease) {
            return claimable ? Optional.of(run) : Optional.empty();
        }

        @Override
        public Optional<StarterRecipeRun> find(String runId) {
            return Optional.of(run);
        }

        @Override
        public void saveDish(String runId, Dish dish) {
            assertThat(run.getDishes()).extracting(Dish::getDishId).contains(dish.getDishId());
        }

        @Override
        public boolean isRunning(String runId) {
            return run.getStatus() == Status.RUNNING;
        }

        @Override
        public boolean changeStatus(String runId, Collection<Status> from, Status to, String pauseReason) {
            if (!from.contains(run.getStatus())) return false;
            run.setStatus(to);
            run.setPauseReason(pauseReason);
            statusChanges.add(to);
            return true;
        }

        @Override
        public boolean closeIfDone(String runId) {
            return false;
        }

        @Override
        public Set<Long> recipesAtWork(Collection<Long> recipeIds) {
            return atWork;
        }
    }

    private final MemoryStore store = new MemoryStore();
    private final StarterRecipeWriter writer = mock(StarterRecipeWriter.class);
    private final StarterRecipeChecks checks = mock(StarterRecipeChecks.class);
    private final StarterRecipeCredits credits = mock(StarterRecipeCredits.class);
    private final StarterRecipeProperties properties = new StarterRecipeProperties();
    private final RecipeAiWorkflowService workflows = mock(RecipeAiWorkflowService.class);
    private final GeneratedRecipeApplier applier = mock(GeneratedRecipeApplier.class);
    private final RecipeTemplateService recipes = mock(RecipeTemplateService.class);
    private final RecipeTemplateRepository recipeRepository = mock(RecipeTemplateRepository.class);
    private final StarterRecipeRunner runner = new StarterRecipeRunner(store, writer, checks, credits, properties, workflows,
            applier, recipes, recipeRepository);

    @BeforeEach
    void setUp() {
        credits(1000);
        RecipeTemplate recipe = new RecipeTemplate();
        recipe.setProcessRevision(4L);
        when(recipeRepository.findById(RECIPE)).thenReturn(Optional.of(recipe));
    }

    // --- starting ------------------------------------------------------------------------------

    @Test
    void everyWaitingDishStartsAtOnce() {
        run(dishes(100, DishStatus.WAITING));
        runner.tick();
        assertThat(store.run.count(DishStatus.WRITING)).isEqualTo(100);
        verify(writer, times(100)).submit(eq(store.run), any());
    }

    @Test
    void onlyAsManyStartAsFitBesideThoseInProgress() {
        properties.setAtOnce(3);
        List<Dish> dishes = dishes(5, DishStatus.WAITING);
        Dish inProgress = dish(DishStatus.MEDIA);
        store.atWork = Set.of(RECIPE);
        dishes.add(inProgress);
        run(dishes);
        runner.tick();
        assertThat(store.run.count(DishStatus.WRITING)).isEqualTo(2);
        verifyNoInteractions(workflows);
    }

    @Test
    void creditsAreKeptForTheRecipesInProgress() {
        credits(29); // Enough for four.
        List<Dish> dishes = dishes(5, DishStatus.WAITING);
        dishes.add(dish(DishStatus.STEPS));
        store.atWork = Set.of(RECIPE);
        run(dishes);
        runner.tick();
        assertThat(store.run.count(DishStatus.WRITING)).isEqualTo(3);
        assertThat(store.statusChanges).isEmpty();
    }

    @Test
    void withoutCreditsForAnotherRecipe_theRunPausesOnceNothingIsInProgress() {
        credits(6);
        Dish inProgress = dish(DishStatus.MEDIA);
        Dish waiting = dishes(1, DishStatus.WAITING).get(0);
        store.atWork = Set.of(RECIPE);
        run(List.of(inProgress, waiting));
        runner.tick();
        assertThat(store.statusChanges).isEmpty();

        inProgress.moveTo(DishStatus.PUBLISHED, Instant.now());
        runner.tick();
        assertThat(store.run.getStatus()).isEqualTo(Status.PAUSED);
        assertThat(store.run.getPauseReason()).isEqualTo(StarterRecipeRunner.NO_CREDITS);
        assertThat(waiting.getStatus()).isEqualTo(DishStatus.WAITING);
    }

    @Test
    void aStoppedRunStartsNothing_butFinishesWhatIsInProgress() {
        Dish inProgress = dish(DishStatus.MEDIA);
        Dish waiting = dishes(1, DishStatus.WAITING).get(0);
        run(List.of(inProgress, waiting));
        store.run.setStatus(Status.STOPPED);
        workflow(RecipeAiWorkflowStatus.COMPLETED);
        runner.tick();
        assertThat(inProgress.getStatus()).isEqualTo(DishStatus.PUBLISHED);
        assertThat(waiting.getStatus()).isEqualTo(DishStatus.WAITING);
        verifyNoInteractions(writer);
    }

    @Test
    void whileAnotherServerHasTheRun_nothingHappens() {
        run(dishes(3, DishStatus.WAITING));
        store.claimable = false;
        runner.tick();
        verifyNoInteractions(writer, workflows);
    }

    @Test
    void afterARestart_aDishNobodyIsWritingIsWrittenAgain() {
        Dish dish = dish(DishStatus.WRITING);
        run(List.of(dish));
        when(writer.isWriting(dish.getDishId())).thenReturn(true);
        runner.tick();
        verify(writer, never()).submit(any(), any());

        when(writer.isWriting(dish.getDishId())).thenReturn(false);
        runner.tick();
        verify(writer).submit(store.run, dish);
    }

    @Test
    void aDishWhoseTextWasJustFinishedIsNotWrittenTwice() {
        Dish asRead = dish(DishStatus.WRITING);
        Dish stored = dish(DishStatus.STEPS);
        stored.setDishId(asRead.getDishId());
        StarterRecipeRun read = runOf(List.of(asRead));
        run(List.of(stored));
        StarterRecipeRunner readsLate = new StarterRecipeRunner(new MemoryStore() {
            @Override
            public Optional<StarterRecipeRun> claimActive(String owner, Duration lease) {
                return Optional.of(read);
            }

            @Override
            public Optional<StarterRecipeRun> find(String runId) {
                return Optional.of(store.run);
            }
        }, writer, checks, credits, properties, workflows, applier, recipes, recipeRepository);
        readsLate.tick();
        verify(writer, never()).submit(any(), any());
    }

    // --- steps ---------------------------------------------------------------------------------

    @Test
    void finishedStepsAreSavedAndApprovedAsTheyAre() {
        Dish dish = dish(DishStatus.STEPS);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL);
        AtomicReference<String> bulkRun = new AtomicReference<>();
        when(applier.apply(ADMIN, RECIPE, "job", "starter-run")).thenReturn(true);
        when(workflows.approve(ADMIN, RECIPE, "wf", 4L)).thenAnswer(invocation -> {
            bulkRun.set(BulkAiRun.current());
            return null;
        });
        runner.tick();
        verify(workflows).approve(ADMIN, RECIPE, "wf", 4L);
        assertThat(dish.getStatus()).isEqualTo(DishStatus.MEDIA);
        assertThat(dish.getStartedOn()).isEqualTo(StarterRecipeRunner.SERVER_ID);
        assertThat(bulkRun.get()).isEqualTo("run");
        assertThat(BulkAiRun.current()).isNull();
    }

    @Test
    void whileAnOpenPageSavesTheSteps_theDishWaits() {
        Dish dish = dish(DishStatus.STEPS);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL);
        when(applier.apply(anyLong(), anyLong(), anyString(), anyString())).thenReturn(false);
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.STEPS);
        verify(workflows, never()).approve(any(), any(), any(), any());
    }

    @Test
    void stepsThatCantBeUsedStartOverFromANewText_once() {
        Dish dish = dish(DishStatus.STEPS);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL);
        when(applier.apply(anyLong(), anyLong(), anyString(), anyString()))
                .thenThrow(new RecipeProcessAiException("The steps AI wrote don't fit together: x"));
        runner.tick();
        verify(workflows).discard(ADMIN, RECIPE, "wf");
        verify(writer).submit(store.run, dish);
        assertThat(dish.getStatus()).isEqualTo(DishStatus.WRITING);
        assertThat(dish.getWorkflowId()).isNull();

        dish.setWorkflowId("wf");
        dish.moveTo(DishStatus.STEPS, Instant.now());
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.FAILED);
        assertThat(dish.getProblem()).startsWith("The steps AI wrote don't fit together");
        assertThat(dish.isRetryable()).isTrue();
    }

    @Test
    void stepsThatAreNotReadyAreNotApproved() {
        Dish dish = dish(DishStatus.STEPS);
        dish.setRetried(true);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL);
        when(applier.apply(anyLong(), anyLong(), anyString(), anyString())).thenReturn(true);
        when(checks.stepsProblem(RECIPE)).thenReturn("The recipe isn't ready yet: Step 2 has no action yet.");
        runner.tick();
        verify(workflows, never()).approve(any(), any(), any(), any());
        assertThat(dish.getStatus()).isEqualTo(DishStatus.FAILED);
        assertThat(dish.getProblem()).contains("Step 2 has no action");
    }

    @Test
    void aRecipeTheAdminApprovedThemselvesGoesOn() {
        Dish dish = dish(DishStatus.STEPS);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS);
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.MEDIA);
    }

    // --- publishing ----------------------------------------------------------------------------

    @Test
    void aCompleteRecipeGoesPublic() {
        Dish dish = dish(DishStatus.MEDIA);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.COMPLETED);
        runner.tick();
        verify(recipes).updateVisibility(RECIPE, ADMIN, Visibility.PUBLIC);
        assertThat(dish.getStatus()).isEqualTo(DishStatus.PUBLISHED);
        assertThat(dish.getProblem()).isNull();
    }

    @Test
    void aRecipeThatFailsACheckStaysPrivate() {
        Dish dish = dish(DishStatus.MEDIA);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.COMPLETED);
        when(checks.publishProblem(ADMIN, dish, "job")).thenReturn("There is already a public recipe with this name.");
        runner.tick();
        verify(recipes, never()).updateVisibility(any(), any(), any());
        assertThat(dish.getStatus()).isEqualTo(DishStatus.NEEDS_LOOK);
        assertThat(dish.isRetryable()).isFalse();
    }

    // --- failures ------------------------------------------------------------------------------

    @Test
    void failedVoiceIsMadeAgainOnce_thenTheRecipeNeedsALook() {
        Dish dish = dish(DishStatus.MEDIA);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.PARTIALLY_COMPLETED, failed(RecipeAiTaskType.NARRATION, null));
        runner.tick();
        verify(workflows).retryTask(ADMIN, RECIPE, "wf", RecipeAiTaskType.NARRATION);
        assertThat(dish.getStatus()).isEqualTo(DishStatus.MEDIA);
        assertThat(dish.isRetried()).isTrue();

        runner.tick();
        verify(workflows, times(1)).retryTask(any(), any(), any(), any());
        assertThat(dish.getStatus()).isEqualTo(DishStatus.NEEDS_LOOK);
        assertThat(dish.getProblem()).isEqualTo("2 of 9 steps have no voice.");
        assertThat(dish.isRetryable()).isTrue();
    }

    @Test
    void picturesAndVoiceThatBothFailedAreBothMadeAgain() {
        Dish dish = dish(DishStatus.MEDIA);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.FAILED, failed(RecipeAiTaskType.VISUALS, null), failed(RecipeAiTaskType.NARRATION, null));
        runner.tick();
        verify(workflows).retryTask(ADMIN, RECIPE, "wf", RecipeAiTaskType.VISUALS);
        verify(workflows).retryTask(ADMIN, RECIPE, "wf", RecipeAiTaskType.NARRATION);
    }

    @Test
    void voiceIsNotAskedForAgainTooEarly() {
        Dish dish = dish(DishStatus.MEDIA);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.PARTIALLY_COMPLETED, failed(RecipeAiTaskType.NARRATION, Instant.now().plusSeconds(20)));
        runner.tick();
        verify(workflows, never()).retryTask(any(), any(), any(), any());
        assertThat(dish.isRetried()).isFalse();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.MEDIA);
    }

    @Test
    void stepsThatFailTwiceFailTheDish() {
        Dish dish = dish(DishStatus.STEPS);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.FAILED, failed(RecipeAiTaskType.PROCESS, null));
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.STEPS);
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.FAILED);
        assertThat(dish.getProblem()).startsWith("The steps could not be made.");
    }

    @Test
    void workCutOffByARestartIsStartedAgain_withoutUsingTheRetryUp() {
        Dish dish = dish(DishStatus.MEDIA);
        dish.setStartedOn(BEFORE_RESTART);
        dish.setRetried(true);
        run(List.of(dish));
        workflow(RecipeAiWorkflowStatus.PARTIALLY_COMPLETED, failed(RecipeAiTaskType.VISUALS, null));
        runner.tick();
        verify(workflows).retryTask(ADMIN, RECIPE, "wf", RecipeAiTaskType.VISUALS);
        assertThat(dish.getStatus()).isEqualTo(DishStatus.MEDIA);

        dish.setRetried(false);
        dish.setStartedOn(BEFORE_RESTART);
        runner.tick();
        assertThat(dish.isRetried()).isFalse();
    }

    @Test
    void aBusySystemMeansWait() {
        Dish dish = dish(DishStatus.STEPS);
        run(List.of(dish));
        when(workflows.getStatus(ADMIN, RECIPE, "wf")).thenThrow(new AiJobAdmission.AiJobLimitException("busy"));
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.STEPS);
        assertThat(dish.isRetried()).isFalse();
    }

    @Test
    void aFailureOfOneDishDoesNotHoldTheOthersUp() {
        Dish broken = dish(DishStatus.STEPS);
        broken.setRecipeId(71L);
        Dish fine = dish(DishStatus.MEDIA);
        run(List.of(broken, fine));
        workflow(RecipeAiWorkflowStatus.COMPLETED);
        when(workflows.getStatus(ADMIN, 71L, "wf")).thenThrow(new IllegalStateException("NullPointerException at x.y"));
        runner.tick();
        assertThat(broken.getStatus()).isEqualTo(DishStatus.FAILED);
        assertThat(broken.getProblem()).doesNotContain("NullPointer");
        assertThat(fine.getStatus()).isEqualTo(DishStatus.PUBLISHED);
    }

    @Test
    void aDeletedRecipeFails_andCanBeMadeAnew() {
        Dish dish = dish(DishStatus.MEDIA);
        run(List.of(dish));
        when(workflows.getStatus(ADMIN, RECIPE, "wf")).thenThrow(new NoSuchElementException("gone"));
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.FAILED);
        assertThat(dish.getRecipeId()).isNull();
        assertThat(dish.getWorkflowId()).isNull();
        assertThat(dish.isRetryable()).isTrue();
    }

    @Test
    void workThatNeverEndsIsGivenUp() {
        Dish dish = dish(DishStatus.MEDIA);
        dish.moveTo(DishStatus.MEDIA, Instant.now().minus(StarterRecipeRunner.STAGE_LIMIT).minusSeconds(1));
        store.atWork = Set.of(RECIPE);
        run(List.of(dish));
        runner.tick();
        assertThat(dish.getStatus()).isEqualTo(DishStatus.FAILED);
    }

    // --- helpers -------------------------------------------------------------------------------

    private void run(List<Dish> dishes) {
        store.run = runOf(dishes);
    }

    private static StarterRecipeRun runOf(List<Dish> dishes) {
        StarterRecipeRun run = new StarterRecipeRun();
        run.setId("run");
        run.setStartedBy(ADMIN);
        run.setCountry("India");
        run.setStatus(Status.RUNNING);
        run.setDishes(new ArrayList<>(dishes));
        return run;
    }

    /** A dish whose recipe exists, waiting for work this process started. */
    private static Dish dish(DishStatus status) {
        Dish dish = new Dish(java.util.UUID.randomUUID().toString(), "Avial", "Kerala", null);
        dish.setRecipeId(RECIPE);
        dish.setWorkflowId("wf");
        dish.setStartedOn(StarterRecipeRunner.SERVER_ID);
        dish.moveTo(status, Instant.now());
        return dish;
    }

    private static List<Dish> dishes(int count, DishStatus status) {
        List<Dish> dishes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Dish dish = new Dish("d" + i, "Dish " + i, null, null);
            dish.moveTo(status, Instant.now());
            dishes.add(dish);
        }
        return dishes;
    }

    /** At 7 credits a recipe. */
    private void credits(int available) {
        when(credits.prices(ADMIN)).thenReturn(new StarterRecipeCredits.Prices(7, 1, available));
    }

    private void workflow(RecipeAiWorkflowStatus status, TaskDTO... tasks) {
        when(workflows.getStatus(ADMIN, RECIPE, "wf")).thenReturn(RecipeAiWorkflowResponseDTO.builder()
                .workflowId("wf").status(status).generationJobId("job").tasks(List.of(tasks)).build());
    }

    private static TaskDTO failed(RecipeAiTaskType type, Instant retryAfter) {
        return TaskDTO.builder().type(type).status(RecipeAiTaskStatus.FAILED).failed(2).total(9).retryable(true)
                .retryAfter(retryAfter).build();
    }
}
