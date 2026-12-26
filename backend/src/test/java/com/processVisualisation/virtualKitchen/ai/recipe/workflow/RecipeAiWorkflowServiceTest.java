package com.processVisualisation.virtualKitchen.ai.recipe.workflow;

import com.processVisualisation.virtualKitchen.ai.platform.preference.AiRunModels;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.RecipeProcessGenerationJobRepository;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.RecipeProcessGenerationJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationJobResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationRequestDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJobStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationStage;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.StepNarrationService;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.dto.StepNarrationResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.RecipeStoryboardJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.RecipeStoryboardRepository;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.dto.RecipeStoryboardResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationService;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.VisualizationJobRepository;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.dto.VisualizationJobResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.model.VisualizationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.model.VisualizationJobStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiTaskSelectionDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowCreateRequestDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowEstimateDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflow;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflowStatus;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeRevisionConflictException;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeDeletedEvent;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessType;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType.NARRATION;
import static com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType.PROCESS;
import static com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType.VISUALS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RecipeAiWorkflowServiceTest {

    private static final Long USER = 7L;
    private static final Long RECIPE = 100L;
    private static final Long MAIN = 10L;
    private static final Long SUB = 11L;
    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");

    private RecipeAiWorkflowRepository workflowRepository;
    private MongoTemplate mongoTemplate;
    private RecipeTemplateRepository recipeRepository;
    private ProcessRepository processRepository;
    private RecipeProcessVisualizationService stepSource;
    private RecipeProcessGenerationJobService generationJobService;
    private RecipeProcessGenerationJobRepository generationJobRepository;
    private RecipeProcessVisualizationJobService visualizationJobService;
    private VisualizationJobRepository visualizationJobRepository;
    private StepNarrationService narrationService;
    private RecipeAiWorkflowEstimator estimator;
    /** The step counts each estimate was priced with. */
    private final List<RecipeAiWorkflowEstimator.StepCounts> pricedCounts = new ArrayList<>();
    private RecipeAiWorkflowService service;

    private RecipeTemplate recipe;
    /** The single stored workflow; mongoTemplate updates are applied to it so the service sees its own writes. */
    private RecipeAiWorkflow stored;
    private final Map<String, RecipeProcessGenerationJob> generationJobs = new HashMap<>();
    private final Map<Long, List<String>> savedStepIds = new HashMap<>();
    /** What the voice service answers for the recipe, by process. */
    private final Map<Long, List<StepNarrationResponseDTO>> narrations = new LinkedHashMap<>();

    @BeforeEach
    void setUp() {
        workflowRepository = mock(RecipeAiWorkflowRepository.class);
        mongoTemplate = mock(MongoTemplate.class);
        recipeRepository = mock(RecipeTemplateRepository.class);
        processRepository = mock(ProcessRepository.class);
        stepSource = mock(RecipeProcessVisualizationService.class);
        generationJobService = mock(RecipeProcessGenerationJobService.class);
        generationJobRepository = mock(RecipeProcessGenerationJobRepository.class);
        visualizationJobService = mock(RecipeProcessVisualizationJobService.class);
        visualizationJobRepository = mock(VisualizationJobRepository.class);
        narrationService = mock(StepNarrationService.class);
        estimator = mock(RecipeAiWorkflowEstimator.class);
        when(estimator.estimate(any(), anyList(), any())).thenAnswer(inv -> {
            RecipeAiWorkflowEstimator.StepCounts counts = inv.getArgument(2);
            pricedCounts.add(counts);
            return RecipeAiWorkflowEstimateDTO.builder().tasks(List.of()).build();
        });
        service = new RecipeAiWorkflowService(workflowRepository, mongoTemplate, recipeRepository, processRepository,
                stepSource, generationJobService, generationJobRepository, visualizationJobService,
                visualizationJobRepository, narrationService, estimator,
                new RecipeAiWorkflowStatusResolver(new RecipeAiWorkflowProperties()),
                Clock.fixed(NOW, ZoneOffset.UTC));

        recipe = new RecipeTemplate();
        recipe.setId(RECIPE);
        recipe.setCreatedBy(USER);
        recipe.setProcessRevision(3L);
        when(recipeRepository.findById(RECIPE)).thenReturn(Optional.of(recipe));

        savedStepIds.put(MAIN, List.of("s1", "s2"));
        savedStepIds.put(SUB, List.of("s3"));
        when(processRepository.findByRecipeId(RECIPE)).thenAnswer(inv -> savedProcesses());
        when(narrationService.listAll(eq(RECIPE), anyList())).thenAnswer(inv -> narrations);
        when(recipeRepository.findAllById(any())).thenAnswer(inv -> List.of(recipe));

        when(workflowRepository.insert(any(RecipeAiWorkflow.class))).thenAnswer(inv -> {
            stored = inv.getArgument(0);
            return stored;
        });
        when(workflowRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(stored).filter(w -> w.getId().equals(inv.getArgument(0))));
        when(workflowRepository.findByActiveKey(any())).thenAnswer(inv ->
                Optional.ofNullable(stored).filter(w -> inv.getArgument(0).equals(w.getActiveKey())));
        when(mongoTemplate.updateFirst(any(Query.class), any(Update.class), eq(RecipeAiWorkflow.class))).thenAnswer(inv -> {
            apply(inv);
            return null;
        });
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(RecipeAiWorkflow.class)))
                .thenAnswer(inv -> {
                    Document criteria = inv.getArgument(0, Query.class).getQueryObject();
                    if (criteria.containsKey("approvedSnapshot") && stored.getApprovedSnapshot() != null) {
                        return null;
                    }
                    apply(inv);
                    return stored;
                });

        when(generationJobRepository.findStateById(any())).thenAnswer(inv -> Optional.ofNullable(generationJobs.get(inv.<String>getArgument(0))));
        when(generationJobService.startJob(eq(USER), eq(RECIPE), any(RecipeProcessGenerationRequestDTO.class))).thenAnswer(inv -> {
            RecipeProcessGenerationJob job = new RecipeProcessGenerationJob();
            job.setId("gen-" + (generationJobs.size() + 1));
            job.setStatus(RecipeProcessGenerationJobStatus.QUEUED);
            job.setStage(RecipeProcessGenerationStage.QUEUED);
            generationJobs.put(job.getId(), job);
            return RecipeProcessGenerationJobResponseDTO.builder().jobId(job.getId()).status("QUEUED").mode("CREATE").build();
        });
        when(visualizationJobService.startJob(eq(USER), eq(RECIPE), anyLong(), anyList())).thenAnswer(inv ->
                VisualizationJobResponseDTO.builder().jobId("viz-" + inv.getArgument(2)).processId(inv.getArgument(2)).build());
        // Jobs this test started are still queued unless a test says otherwise.
        when(visualizationJobRepository.findAllById(any())).thenAnswer(inv -> {
            List<VisualizationJob> jobs = new ArrayList<>();
            inv.<Iterable<String>>getArgument(0).forEach(id -> jobs.add(vizJob(id, VisualizationJobStatus.QUEUED, 1, 0)));
            jobs.forEach(job -> {
                job.getStepResults().clear();
                job.setCompletedSteps(0);
            });
            return jobs;
        });
    }

    // --- create --------------------------------------------------------------------------------

    @Test
    void creatingWithProcessStartsOnlyTheGeneration() {
        RecipeAiWorkflowResponseDTO created = service.create(USER, RECIPE, request("Boil 2 eggs", true));

        ArgumentCaptor<RecipeProcessGenerationRequestDTO> generation = ArgumentCaptor.forClass(RecipeProcessGenerationRequestDTO.class);
        verify(generationJobService).startJob(eq(USER), eq(RECIPE), generation.capture());
        assertEquals("Boil 2 eggs", generation.getValue().getRecipeText());
        assertEquals(RecipeAiWorkflowStatus.GENERATING_PROCESS, created.getStatus());
        assertEquals(List.of(PROCESS, VISUALS, NARRATION), created.getSelectedTasks());
        assertEquals("gen-1", created.getGeneration().getJobId());
        assertEquals(RecipeAiTaskStatus.PENDING, task(created, VISUALS).getStatus());
        // No downstream work, and no image/TTS credits, before approval.
        verifyNoInteractions(visualizationJobService, narrationService);
    }

    @Test
    void theRunsModelChoicesAreStoredAndInScopeWhileItsJobsStart() {
        java.util.concurrent.atomic.AtomicReference<String> textModelAtStart = new java.util.concurrent.atomic.AtomicReference<>();
        when(generationJobService.startJob(eq(USER), eq(RECIPE), any(RecipeProcessGenerationRequestDTO.class))).thenAnswer(inv -> {
            // The pools copy this MDC onto the job's threads, so every AI request of the run sees the choice.
            textModelAtStart.set(AiRunModels.keyFor(AiCapability.TEXT_TO_TEXT).orElse(null));
            return RecipeProcessGenerationJobResponseDTO.builder().jobId("gen-1").status("QUEUED").mode("CREATE").build();
        });
        RecipeAiWorkflowCreateRequestDTO request = request("Boil 2 eggs", true);
        request.getSelection().setModelKeys(new LinkedHashMap<>(Map.of("TEXT_TO_TEXT", "premium-text", "TEXT_TO_IMAGE", "")));

        service.create(USER, RECIPE, request);

        assertEquals("premium-text", textModelAtStart.get());
        assertEquals(Map.of("TEXT_TO_TEXT", "premium-text"), stored.getModelKeys(), "blank choices are dropped");
        assertTrue(AiRunModels.keyFor(AiCapability.TEXT_TO_TEXT).isEmpty(), "the choice doesn't leak past the start");
    }

    @Test
    void creatingWithoutProcessWaitsForApprovalOfTheExistingProcess() {
        RecipeAiWorkflowResponseDTO created = service.create(USER, RECIPE,
                new RecipeAiWorkflowCreateRequestDTO(new RecipeAiTaskSelectionDTO(List.of(VISUALS), false), null));

        assertEquals(RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL, created.getStatus());
        assertEquals(RecipeAiTaskStatus.SKIPPED, task(created, PROCESS).getStatus());
        assertEquals(RecipeAiTaskStatus.WAITING_FOR_APPROVAL, task(created, VISUALS).getStatus());
        assertTrue(created.isCancellable());
        verifyNoInteractions(generationJobService, visualizationJobService, narrationService);
    }

    @Test
    void visualsWithoutProcessNeedExistingSteps() {
        savedStepIds.put(MAIN, List.of());
        savedStepIds.put(SUB, List.of());

        assertThrows(RecipeAiWorkflowException.class, () -> service.create(USER, RECIPE,
                new RecipeAiWorkflowCreateRequestDTO(new RecipeAiTaskSelectionDTO(List.of(NARRATION), false), null)));
        verify(workflowRepository, never()).insert(any(RecipeAiWorkflow.class));
    }

    @Test
    void anOpenWorkflowIsReusedInsteadOfDuplicated() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        RecipeAiWorkflowResponseDTO second = service.create(USER, RECIPE, request("Fry an egg", true));

        assertTrue(second.isReused());
        verify(generationJobService).startJob(eq(USER), eq(RECIPE), any(RecipeProcessGenerationRequestDTO.class));
    }

    @Test
    void onlyTheOwnerCanStartIt() {
        assertThrows(RecipeAccessDeniedException.class, () -> service.create(99L, RECIPE, request("Boil 2 eggs", true)));
    }

    @Test
    void aFailedGenerationStartClosesTheWorkflow() {
        when(generationJobService.startJob(eq(USER), eq(RECIPE), any(RecipeProcessGenerationRequestDTO.class)))
                .thenThrow(new IllegalStateException("pool down"));

        assertThrows(IllegalStateException.class, () -> service.create(USER, RECIPE, request("Boil 2 eggs", true)));
        assertEquals(RecipeAiWorkflowStatus.FAILED, stored.getStatus());
        assertNull(stored.getActiveKey());
    }

    // --- process generation outcome ------------------------------------------------------------

    @Test
    void failedGenerationFailsTheWorkflowAndCanBeRetried() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        generationJobs.get("gen-1").setStatus(RecipeProcessGenerationJobStatus.FAILED);
        generationJobs.get("gen-1").setErrorMessage("The AI returned an invalid process");

        RecipeAiWorkflowResponseDTO status = service.getStatus(USER, RECIPE, stored.getId());
        assertEquals(RecipeAiWorkflowStatus.FAILED, status.getStatus());
        assertEquals(RecipeAiTaskStatus.SKIPPED, task(status, VISUALS).getStatus());
        assertNull(stored.getActiveKey(), "a finished workflow no longer blocks the recipe");

        RecipeAiWorkflowResponseDTO retried = service.retryTask(USER, RECIPE, stored.getId(), PROCESS);
        assertEquals(RecipeAiWorkflowStatus.GENERATING_PROCESS, retried.getStatus());
        assertEquals("gen-2", stored.getGenerationJobId());
        verifyNoInteractions(visualizationJobService, narrationService);
    }

    @Test
    void completedGenerationWaitsForApproval() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        completeGeneration(false);

        RecipeAiWorkflowResponseDTO status = service.getStatus(USER, RECIPE, stored.getId());
        assertEquals(RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL, status.getStatus());
        assertFalse(status.isGenerationApplied());
        verifyNoInteractions(visualizationJobService, narrationService);
    }

    // --- approval ------------------------------------------------------------------------------

    @Test
    void approvalIsRefusedUntilTheGeneratedProcessReachedTheEditor() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        completeGeneration(false);

        assertThrows(RecipeAiWorkflowException.class, () -> service.approve(USER, RECIPE, stored.getId(), 3L));
        verifyNoInteractions(visualizationJobService, narrationService);
    }

    @Test
    void approvalIsRefusedWhenTheSavedRecipeMovedOn() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        completeGeneration(true);
        recipe.setProcessRevision(4L); // saved again after the editor's approval snapshot

        assertThrows(RecipeRevisionConflictException.class, () -> service.approve(USER, RECIPE, stored.getId(), 3L));
        assertNull(stored.getApprovedSnapshot());
        verifyNoInteractions(visualizationJobService, narrationService);
    }

    @Test
    void approvalStartsTheSelectedTasksFromTheEditedSavedProcess() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        completeGeneration(true);
        // The user edited the generated process before approving: a step was replaced and one added.
        savedStepIds.put(MAIN, List.of("s1", "s2-edited", "s4-new"));

        RecipeAiWorkflowResponseDTO approved = service.approve(USER, RECIPE, stored.getId(), 3L);

        assertEquals(RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS, approved.getStatus());
        assertEquals(3L, approved.getApprovedRevision());
        assertEquals(List.of("s1", "s2-edited", "s4-new"), stored.getApprovedSnapshot().getProcesses().get(0).getStepIds());
        // Both processes share one prompt scope, so their image prompts are written in a single text call.
        verify(visualizationJobService).startJob(eq(USER), eq(RECIPE), eq(MAIN), argThat(scope -> scope.containsAll(List.of(MAIN, SUB))));
        verify(visualizationJobService).startJob(eq(USER), eq(RECIPE), eq(SUB), argThat(scope -> scope.containsAll(List.of(MAIN, SUB))));
        verify(narrationService).ensureAll(USER, RECIPE, MAIN, List.of("s1", "s2-edited", "s4-new"));
        verify(narrationService).ensureAll(USER, RECIPE, SUB, List.of("s3"));
        assertEquals(List.of("viz-10", "viz-11"), stored.getVisualizationJobs().stream().map(RecipeAiWorkflow.VisualizationJobRef::getJobId).toList());
    }

    @Test
    void approvalNarratesEveryProcessAsOneBatch_soTheRunIsChargedOnce() {
        StepNarrationService.NarrationBatch batch = mock(StepNarrationService.NarrationBatch.class);
        List<String> ttsModelAtSubmit = new ArrayList<>();
        org.mockito.Mockito.doAnswer(inv -> {
            ttsModelAtSubmit.add(AiRunModels.keyFor(AiCapability.TEXT_TO_SPEECH).orElse(null));
            return null;
        }).when(batch).close();
        when(narrationService.openBatch(USER)).thenReturn(batch);
        RecipeAiTaskSelectionDTO selection = new RecipeAiTaskSelectionDTO(List.of(PROCESS, NARRATION), false);
        selection.setModelKeys(new LinkedHashMap<>(Map.of("TEXT_TO_SPEECH", "run-tts")));
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(selection, "Boil 2 eggs"));
        completeGeneration(true);

        service.approve(USER, RECIPE, stored.getId(), 3L);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(narrationService, batch);
        order.verify(narrationService).openBatch(USER);
        order.verify(narrationService).ensureAll(USER, RECIPE, MAIN, List.of("s1", "s2"));
        order.verify(narrationService).ensureAll(USER, RECIPE, SUB, List.of("s3"));
        order.verify(batch).close();
        verify(narrationService, org.mockito.Mockito.times(1)).openBatch(USER);
        assertEquals(List.of("run-tts"), ttsModelAtSubmit, "the batch submits while the run's models are in scope");
    }

    @Test
    void modelsPickedAtApprovalReplaceTheRunsChoices() {
        List<String> ttsModelAtStart = new ArrayList<>();
        when(narrationService.ensureAll(eq(USER), eq(RECIPE), anyLong(), anyList())).thenAnswer(inv -> {
            ttsModelAtStart.add(AiRunModels.keyFor(AiCapability.TEXT_TO_SPEECH).orElse(null));
            return List.of();
        });
        RecipeAiTaskSelectionDTO selection = new RecipeAiTaskSelectionDTO(List.of(PROCESS, NARRATION), false);
        selection.setModelKeys(new LinkedHashMap<>(Map.of("TEXT_TO_TEXT", "premium-text", "TEXT_TO_SPEECH", "old-tts")));
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(selection, "Boil 2 eggs"));
        completeGeneration(true);

        RecipeAiWorkflowResponseDTO approved = service.approve(USER, RECIPE, stored.getId(), 3L,
                new LinkedHashMap<>(Map.of("TEXT_TO_SPEECH", "new-tts")));

        assertEquals(List.of("new-tts", "new-tts"), ttsModelAtStart);
        assertEquals(Map.of("TEXT_TO_TEXT", "premium-text", "TEXT_TO_SPEECH", "new-tts"), stored.getModelKeys(),
                "capabilities not picked again keep the run's choice");
        assertEquals(stored.getModelKeys(), approved.getModelKeys());
    }

    @Test
    void aBlankModelAtApprovalGoesBackToTheAccountSetting() {
        RecipeAiTaskSelectionDTO selection = new RecipeAiTaskSelectionDTO(List.of(PROCESS, NARRATION), false);
        selection.setModelKeys(new LinkedHashMap<>(Map.of("TEXT_TO_SPEECH", "old-tts")));
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(selection, "Boil 2 eggs"));
        completeGeneration(true);

        service.approve(USER, RECIPE, stored.getId(), 3L, new LinkedHashMap<>(Map.of("TEXT_TO_SPEECH", "")));

        assertEquals(Map.of(), stored.getModelKeys());
    }

    @Test
    void aRetryRunsWithTheModelsPickedForIt() {
        approvedWorkflow(VISUALS);
        stored.setVisualizationJobs(new ArrayList<>(List.of(
                new RecipeAiWorkflow.VisualizationJobRef(MAIN, "j-main"),
                new RecipeAiWorkflow.VisualizationJobRef(SUB, "j-sub"))));
        doReturn(List.of(
                vizJob("j-main", VisualizationJobStatus.COMPLETED, 2, 2),
                vizJob("j-sub", VisualizationJobStatus.COMPLETED_WITH_ERRORS, 1, 0)))
                .when(visualizationJobRepository).findAllById(any());
        List<String> imageModelAtStart = new ArrayList<>();
        when(visualizationJobService.startJob(eq(USER), eq(RECIPE), anyLong(), anyList())).thenAnswer(inv -> {
            imageModelAtStart.add(AiRunModels.keyFor(AiCapability.TEXT_TO_IMAGE).orElse(null));
            return VisualizationJobResponseDTO.builder().jobId("viz-retry").processId(inv.getArgument(2)).build();
        });

        service.retryTask(USER, RECIPE, stored.getId(), VISUALS, new LinkedHashMap<>(Map.of("TEXT_TO_IMAGE", "better-image")));

        assertEquals(List.of("better-image"), imageModelAtStart);
        assertEquals(Map.of("TEXT_TO_IMAGE", "better-image"), stored.getModelKeys());
    }

    @Test
    void theRunsNarrationModelIsInScopeWhileNarrationStarts() {
        List<String> ttsModelAtStart = new ArrayList<>();
        when(narrationService.ensureAll(eq(USER), eq(RECIPE), anyLong(), anyList())).thenAnswer(inv -> {
            ttsModelAtStart.add(AiRunModels.keyFor(AiCapability.TEXT_TO_SPEECH).orElse(null));
            return List.of();
        });
        RecipeAiTaskSelectionDTO selection = new RecipeAiTaskSelectionDTO(List.of(PROCESS, NARRATION), false);
        selection.setModelKeys(new LinkedHashMap<>(Map.of("TEXT_TO_SPEECH", "deepinfra-mimo-tts")));
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(selection, "Boil 2 eggs"));
        completeGeneration(true);

        service.approve(USER, RECIPE, stored.getId(), 3L);

        assertEquals(List.of("deepinfra-mimo-tts", "deepinfra-mimo-tts"), ttsModelAtStart, "main and preparation process both");
        assertTrue(AiRunModels.keyFor(AiCapability.TEXT_TO_SPEECH).isEmpty());
    }

    @Test
    void approvalDoesNotStartUnselectedTasks() {
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(new RecipeAiTaskSelectionDTO(List.of(PROCESS, NARRATION), false), "Boil 2 eggs"));
        completeGeneration(true);

        service.approve(USER, RECIPE, stored.getId(), 3L);

        verify(visualizationJobService, never()).startJob(any(), any(), any(), any());
        verify(narrationService).ensureAll(USER, RECIPE, MAIN, List.of("s1", "s2"));
    }

    @Test
    void approvalForVisualsOrNarrationIsRefusedWhileTheRecipeIsNotReady() {
        // The main process has nothing in it: there is no recipe to visualize or narrate yet.
        when(processRepository.findByRecipeId(RECIPE)).thenAnswer(inv -> List.of(process(MAIN, ProcessType.MAIN), savedPreparation()));
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(new RecipeAiTaskSelectionDTO(List.of(PROCESS, NARRATION), false), "Boil 2 eggs"));
        completeGeneration(true);

        RecipeAiWorkflowException error = assertThrows(RecipeAiWorkflowException.class, () -> service.approve(USER, RECIPE, stored.getId(), 3L));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, error.getStatus());
        verifyNoInteractions(narrationService);
    }

    @Test
    void processOnlyApprovalCompletesWithoutDownstreamWork() {
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(new RecipeAiTaskSelectionDTO(List.of(PROCESS), false), "Boil 2 eggs"));
        completeGeneration(true);

        service.approve(USER, RECIPE, stored.getId(), 3L);
        RecipeAiWorkflowResponseDTO status = service.getStatus(USER, RECIPE, stored.getId());

        assertEquals(RecipeAiWorkflowStatus.COMPLETED, status.getStatus());
        verifyNoInteractions(visualizationJobService, narrationService);
    }

    @Test
    void visualsFailingToStartDoesNotBlockNarration() {
        when(visualizationJobService.startJob(eq(USER), eq(RECIPE), anyLong(), anyList())).thenThrow(new IllegalStateException("queue full"));
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        completeGeneration(true);

        RecipeAiWorkflowResponseDTO approved = service.approve(USER, RECIPE, stored.getId(), 3L);

        verify(narrationService).ensureAll(USER, RECIPE, MAIN, List.of("s1", "s2"));
        verify(narrationService).ensureAll(USER, RECIPE, SUB, List.of("s3"));
        assertEquals(RecipeAiTaskStatus.FAILED, task(approved, VISUALS).getStatus());
        assertTrue(task(approved, VISUALS).isRetryable());
    }

    @Test
    void approvingTwiceStartsTheWorkOnce() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        completeGeneration(true);
        service.approve(USER, RECIPE, stored.getId(), 3L);

        assertThrows(RecipeAiWorkflowException.class, () -> service.approve(USER, RECIPE, stored.getId(), 3L));
        verify(visualizationJobService).startJob(eq(USER), eq(RECIPE), eq(MAIN), anyList());
    }

    // --- retry ---------------------------------------------------------------------------------

    @Test
    void retryingVisualsRestartsOnlyProcessesWithFailures() {
        approvedWorkflow(VISUALS);
        stored.setVisualizationJobs(new ArrayList<>(List.of(
                new RecipeAiWorkflow.VisualizationJobRef(MAIN, "j-main"),
                new RecipeAiWorkflow.VisualizationJobRef(SUB, "j-sub"))));
        doReturn(List.of(
                vizJob("j-main", VisualizationJobStatus.COMPLETED, 2, 2),
                vizJob("j-sub", VisualizationJobStatus.COMPLETED_WITH_ERRORS, 1, 0)))
                .when(visualizationJobRepository).findAllById(any());

        service.retryTask(USER, RECIPE, stored.getId(), VISUALS);

        verify(visualizationJobService).startJob(eq(USER), eq(RECIPE), eq(SUB), anyList());
        verify(visualizationJobService, never()).startJob(eq(USER), eq(RECIPE), eq(MAIN), anyList());
        assertEquals("viz-11", stored.getVisualizationJobs().get(1).getJobId());
        assertEquals("j-main", stored.getVisualizationJobs().get(0).getJobId(), "finished images are kept");
    }

    @Test
    void retryingNarrationReRequestsOnlyFailedSteps() {
        approvedWorkflow(NARRATION);
        narrations.put(MAIN, List.of(narration("s1", "READY"), narration("s2", "FAILED")));
        narrations.put(SUB, List.of(narration("s3", "READY")));

        service.retryTask(USER, RECIPE, stored.getId(), NARRATION);

        verify(narrationService).ensureAll(USER, RECIPE, MAIN, List.of("s2"));
        verify(narrationService, never()).ensureAll(eq(USER), eq(RECIPE), eq(SUB), any());
    }

    // --- keep or replace existing images/narration ---------------------------------------------------

    @Test
    void regenerateChosenAtCreation_approvalStartsVisualsAndNarrationThatReplaceWhatExists() {
        when(visualizationJobService.startJob(eq(USER), eq(RECIPE), anyLong(), anyList(), eq(true))).thenAnswer(inv ->
                VisualizationJobResponseDTO.builder().jobId("viz-new-" + inv.getArgument(2)).processId(inv.getArgument(2)).build());
        RecipeAiTaskSelectionDTO selection = new RecipeAiTaskSelectionDTO(List.of(PROCESS, VISUALS, NARRATION), false);
        selection.setOverwriteExisting(true);
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(selection, "Boil 2 eggs"));
        completeGeneration(true);
        assertTrue(stored.isOverwriteExisting());

        RecipeAiWorkflowResponseDTO approved = service.approve(USER, RECIPE, stored.getId(), 3L);

        assertTrue(approved.isOverwriteExisting());
        verify(visualizationJobService).startJob(eq(USER), eq(RECIPE), eq(MAIN), anyList(), eq(true));
        verify(visualizationJobService, never()).startJob(eq(USER), eq(RECIPE), eq(MAIN), anyList());
        verify(narrationService).ensureAll(eq(USER), eq(RECIPE), eq(MAIN), anyList(), eq(true));
    }

    @Test
    void keepIsTheDefault_andApprovalCanSwitchToRegenerate() {
        service.create(USER, RECIPE, new RecipeAiWorkflowCreateRequestDTO(
                new RecipeAiTaskSelectionDTO(List.of(PROCESS, NARRATION), false), "Boil 2 eggs"));
        completeGeneration(true);
        assertFalse(stored.isOverwriteExisting());

        service.approve(USER, RECIPE, stored.getId(), 3L, null, true);

        assertTrue(stored.isOverwriteExisting());
        verify(narrationService).ensureAll(eq(USER), eq(RECIPE), eq(MAIN), anyList(), eq(true));
    }

    @Test
    void estimate_countsExistingNarration_andPricesItOnlyWhenReplacing() {
        narrations.put(MAIN, List.of(narration("s1", "READY"), narration("s2", "FAILED")));
        narrations.put(SUB, List.of(narration("s3", "READY")));
        RecipeAiTaskSelectionDTO keep = new RecipeAiTaskSelectionDTO(List.of(NARRATION), false);
        RecipeAiTaskSelectionDTO replace = new RecipeAiTaskSelectionDTO(List.of(NARRATION), false);
        replace.setOverwriteExisting(true);

        RecipeAiWorkflowEstimateDTO kept = service.estimate(USER, RECIPE, keep);
        service.estimate(USER, RECIPE, replace);

        assertEquals(2, kept.getExistingNarrations());
        assertEquals(1, pricedCounts.get(0).maxNarrationSteps(), "only the failed step is narrated");
        assertEquals(3, pricedCounts.get(1).maxNarrationSteps(), "every step is narrated again");
    }

    @Test
    void estimate_countsTheStoryboard_whenItIsOutdatedAlthoughEveryStepHasAnImage() {
        RecipeStoryboardJobService storyboards = mock(RecipeStoryboardJobService.class);
        service.setStoryboard(storyboards, mock(RecipeStoryboardRepository.class), null);
        List<Process> pictured = savedProcesses();
        pictured.forEach(process -> process.getNodes().forEach(node ->
                node.getData().put("imageUrl", "https://store/" + node.getId() + ".png")));
        when(processRepository.findByRecipeId(RECIPE)).thenReturn(pictured);
        RecipeAiTaskSelectionDTO visuals = new RecipeAiTaskSelectionDTO(List.of(VISUALS), false);

        when(storyboards.findLatest(USER, RECIPE)).thenReturn(Optional.of(storyboard(false)));
        service.estimate(USER, RECIPE, visuals);
        when(storyboards.findLatest(USER, RECIPE)).thenReturn(Optional.of(storyboard(true)));
        service.estimate(USER, RECIPE, visuals);

        assertEquals(0, pricedCounts.get(0).maxVisualSteps(), "the pictures still match the steps");
        assertEquals(1, pricedCounts.get(1).maxVisualSteps(), "the recipe changed, so the picture is drawn again");
    }

    private static RecipeStoryboardResponseDTO storyboard(boolean outdated) {
        return RecipeStoryboardResponseDTO.builder().outdated(outdated).build();
    }

    @Test
    void estimateNewRecipe_pricesEveryTask_withoutARecipe() {
        RecipeAiWorkflowEstimator.StepCounts assumed = new RecipeAiWorkflowEstimator.StepCounts(4, 8, 4, 8, false, true);
        when(estimator.assumedStepCounts()).thenReturn(assumed);

        service.estimateNewRecipe(USER);

        verify(estimator).estimate(USER, List.of(PROCESS, VISUALS, NARRATION), assumed);
        verifyNoInteractions(recipeRepository, processRepository, workflowRepository);
    }

    @Test
    void findOpenRecipeIds_listsTheUsersOpenRuns_newestFirst() {
        when(workflowRepository.findTop10ByUserIdAndActiveKeyNotNullAndBulkRunIdIsNullOrderByCreatedAtDesc(USER))
                .thenReturn(List.of(openRunOf(12L), openRunOf(4L)));
        doReturn(List.of(recipe(4L), recipe(12L))).when(recipeRepository).findAllById(any());

        assertEquals(List.of(12L, 4L), service.findOpenRecipeIds(USER));
    }

    @Test
    void findOpenRecipeIds_leavesOutAndClosesTheRunsOfRecipesThatAreGone() {
        stored = openRunOf(4L);
        when(workflowRepository.findTop10ByUserIdAndActiveKeyNotNullAndBulkRunIdIsNullOrderByCreatedAtDesc(USER)).thenReturn(List.of(openRunOf(12L), stored));
        doReturn(List.of(recipe(12L))).when(recipeRepository).findAllById(any());
        when(workflowRepository.findByRecipeIdInAndActiveKeyNotNull(List.of(4L))).thenReturn(List.of(stored));

        assertEquals(List.of(12L), service.findOpenRecipeIds(USER));
        assertEquals(RecipeAiWorkflowStatus.CANCELLED, stored.getStatus());
        assertNull(stored.getActiveKey());
    }

    @Test
    void deletingARecipeClosesItsRuns() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        when(workflowRepository.findByRecipeIdInAndActiveKeyNotNull(List.of(RECIPE))).thenReturn(List.of(stored));

        service.onRecipesDeleted(new RecipeDeletedEvent(List.of(RECIPE), USER));

        assertEquals(RecipeAiWorkflowStatus.CANCELLED, stored.getStatus());
        assertNull(stored.getActiveKey());
    }

    // --- interrupted runs ----------------------------------------------------------------------

    @Test
    void aRunWhoseGenerationWasNeverStarted_isWaitedForBriefly_thenFailsAndCanBeRetried() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        stored.setGenerationJobId(null); // the server stopped between saving the run and starting its job
        lastTouched(NOW.minusSeconds(30));
        assertEquals(RecipeAiWorkflowStatus.GENERATING_PROCESS, service.getStatus(USER, RECIPE, stored.getId()).getStatus());

        lastTouched(NOW.minusSeconds(180));
        RecipeAiWorkflowResponseDTO status = service.getStatus(USER, RECIPE, stored.getId());

        assertEquals(RecipeAiWorkflowStatus.FAILED, status.getStatus());
        assertTrue(task(status, PROCESS).isRetryable());
        assertNull(stored.getActiveKey(), "it no longer blocks the recipe");
    }

    @Test
    void anApprovalInterruptedBeforeItsWorkStarted_isWaitedForBriefly_thenFailsAndCanBeRetried() {
        approvedWorkflow(VISUALS, NARRATION);
        stored.setStatus(RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS);
        stored.setDownstreamStarting(true);
        narrations.put(MAIN, List.of(narration("s1", "NOT_GENERATED"), narration("s2", "NOT_GENERATED")));
        narrations.put(SUB, List.of(narration("s3", "NOT_GENERATED")));
        assertEquals(RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS, service.getStatus(USER, RECIPE, stored.getId()).getStatus());

        stored.getApprovedSnapshot().setApprovedAt(NOW.minusSeconds(180));
        RecipeAiWorkflowResponseDTO status = service.getStatus(USER, RECIPE, stored.getId());

        assertTrue(status.getStatus().isTerminal());
        assertTrue(task(status, VISUALS).isRetryable());
        assertTrue(task(status, NARRATION).isRetryable());
    }

    @Test
    void aRetryThatCannotStart_leavesTheRecipeFreeForANewRun() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        generationJobs.get("gen-1").setStatus(RecipeProcessGenerationJobStatus.FAILED);
        service.getStatus(USER, RECIPE, stored.getId());
        when(generationJobService.startJob(eq(USER), eq(RECIPE), any(RecipeProcessGenerationRequestDTO.class)))
                .thenThrow(new IllegalStateException("queue full"));

        assertThrows(IllegalStateException.class, () -> service.retryTask(USER, RECIPE, stored.getId(), PROCESS));

        assertNull(stored.getActiveKey());
    }

    @Test
    void aFinishedRunStillHoldingTheRecipe_doesNotBlockANewOne() {
        approvedWorkflow(NARRATION);
        stored.setActiveKey(RecipeAiWorkflowService.activeKey(RECIPE));
        narrations.put(MAIN, List.of(narration("s1", "READY"), narration("s2", "FAILED")));
        narrations.put(SUB, List.of(narration("s3", "READY")));
        lastTouched(NOW.minusSeconds(180));

        RecipeAiWorkflowResponseDTO created = service.create(USER, RECIPE, request("Boil 2 eggs", true));

        assertFalse(created.isReused());
        assertEquals(RecipeAiWorkflowStatus.GENERATING_PROCESS, created.getStatus());
    }

    @Test
    void retryNeverReplacesWhatWasMade_evenWhenTheRunRegenerates() {
        approvedWorkflow(NARRATION);
        stored.setOverwriteExisting(true);
        narrations.put(MAIN, List.of(narration("s1", "READY"), narration("s2", "FAILED")));
        narrations.put(SUB, List.of(narration("s3", "READY")));

        service.retryTask(USER, RECIPE, stored.getId(), NARRATION);

        verify(narrationService).ensureAll(USER, RECIPE, MAIN, List.of("s2"));
        verify(narrationService, never()).ensureAll(any(), any(), any(), any(), eq(true));
    }

    @Test
    void aTaskThatHasNotFailedCannotBeRetried() {
        approvedWorkflow(NARRATION);
        narrations.put(MAIN, List.of(narration("s1", "READY"), narration("s2", "READY")));
        narrations.put(SUB, List.of(narration("s3", "READY")));

        assertThrows(RecipeAiWorkflowException.class, () -> service.retryTask(USER, RECIPE, stored.getId(), NARRATION));
        assertThrows(RecipeAiWorkflowException.class, () -> service.retryTask(USER, RECIPE, stored.getId(), VISUALS));
    }

    // --- discard -------------------------------------------------------------------------------

    @Test
    void discardIsOnlyPossibleWhileNothingRuns() {
        service.create(USER, RECIPE, request("Boil 2 eggs", true));
        assertThrows(RecipeAiWorkflowException.class, () -> service.discard(USER, RECIPE, stored.getId()),
                "generation is running and can't be stopped");

        completeGeneration(false);
        RecipeAiWorkflowResponseDTO discarded = service.discard(USER, RECIPE, stored.getId());

        assertEquals(RecipeAiWorkflowStatus.CANCELLED, discarded.getStatus());
        assertNull(stored.getActiveKey());
        assertThrows(RecipeAiWorkflowException.class, () -> service.approve(USER, RECIPE, stored.getId(), 3L));
        verifyNoInteractions(visualizationJobService, narrationService);
    }

    // --- helpers -------------------------------------------------------------------------------

    private static RecipeAiWorkflowCreateRequestDTO request(String recipeText, boolean completeExperience) {
        return new RecipeAiWorkflowCreateRequestDTO(new RecipeAiTaskSelectionDTO(List.of(), completeExperience), recipeText);
    }

    private void completeGeneration(boolean applied) {
        RecipeProcessGenerationJob job = generationJobs.get(stored.getGenerationJobId());
        job.setStatus(RecipeProcessGenerationJobStatus.COMPLETED);
        job.setStage(RecipeProcessGenerationStage.COMPLETED);
        job.setResultAppliedAt(applied ? NOW : null);
    }

    private void approvedWorkflow(RecipeAiTaskType... downstream) {
        stored = new RecipeAiWorkflow();
        stored.setId("wf-approved");
        stored.setRecipeId(RECIPE);
        stored.setUserId(USER);
        stored.setSelectedTasks(List.of(downstream));
        stored.setStatus(RecipeAiWorkflowStatus.PARTIALLY_COMPLETED);
        stored.setApprovedSnapshot(new RecipeAiWorkflow.ApprovedSnapshot(3L, NOW, List.of(
                new RecipeAiWorkflow.ApprovedProcess(MAIN, "Main", List.of("s1", "s2")),
                new RecipeAiWorkflow.ApprovedProcess(SUB, "Sub", List.of("s3")))));
    }

    private static RecipeAiWorkflowResponseDTO.TaskDTO task(RecipeAiWorkflowResponseDTO dto, RecipeAiTaskType type) {
        return dto.getTasks().stream().filter(task -> task.getType() == type).findFirst().orElseThrow();
    }

    private void lastTouched(Instant at) {
        stored.setCreatedAt(at);
        stored.setUpdatedAt(at);
    }

    private static RecipeTemplate recipe(Long id) {
        RecipeTemplate recipe = new RecipeTemplate();
        recipe.setId(id);
        return recipe;
    }

    private static RecipeAiWorkflow openRunOf(Long recipeId) {
        RecipeAiWorkflow workflow = new RecipeAiWorkflow();
        workflow.setId("wf-" + recipeId);
        workflow.setRecipeId(recipeId);
        workflow.setActiveKey(RecipeAiWorkflowService.activeKey(recipeId));
        return workflow;
    }

    /** The recipe as saved: a main process whose first step uses what the Preparation's last step makes. */
    private List<Process> savedProcesses() {
        List<String> preparationSteps = savedStepIds.get(SUB);
        Process main = process(MAIN, ProcessType.MAIN);
        for (String stepId : savedStepIds.get(MAIN)) {
            Map<String, Object> step = new LinkedHashMap<>(Map.of("action", "add", "actionDescription", "Do " + stepId));
            if (main.getNodes().isEmpty() && !preparationSteps.isEmpty()) {
                step.put("actionOn", Map.of("processes", List.of(Map.of("processId", SUB,
                        "stepId", preparationSteps.get(preparationSteps.size() - 1)))));
            }
            append(main, stepNode(stepId, step));
        }
        return List.of(main, savedPreparation());
    }

    private Process savedPreparation() {
        Process preparation = process(SUB, ProcessType.SUBPROCESS);
        savedStepIds.get(SUB).forEach(stepId -> append(preparation, stepNode(stepId,
                Map.of("action", "boil", "actionDescription", "Do " + stepId, "expectedOutput", "Result of " + stepId))));
        return preparation;
    }

    /** Adds a step after the process's last one. */
    private static void append(Process process, Process.ProcessNode node) {
        if (!process.getNodes().isEmpty()) {
            Process.ProcessEdge edge = new Process.ProcessEdge();
            edge.setSource(process.getNodes().get(process.getNodes().size() - 1).getId());
            edge.setTarget(node.getId());
            edge.setId(edge.getSource() + "-" + edge.getTarget());
            process.getEdges().add(edge);
        }
        process.getNodes().add(node);
    }

    private static Process.ProcessNode stepNode(String id, Map<String, Object> step) {
        Process.ProcessNode node = new Process.ProcessNode();
        node.setId(id);
        node.setKind(ProcessNodeKind.STEP);
        node.setData(new LinkedHashMap<>(Map.of("step", step)));
        return node;
    }

    private static Process process(Long id, ProcessType type) {
        Process process = new Process();
        process.setId(id);
        process.setType(type);
        process.setRecipeId(RECIPE);
        process.setName(type.name());
        return process;
    }

    private static VisualizationJob vizJob(String id, VisualizationJobStatus status, int total, int succeeded) {
        VisualizationJob job = new VisualizationJob();
        job.setId(id);
        job.setStatus(status);
        job.setTotalSteps(total);
        for (int i = 0; i < total; i++) {
            VisualizationJob.StepResult result = new VisualizationJob.StepResult();
            result.setStepId("step-" + i);
            result.setSuccess(i < succeeded);
            job.getStepResults().add(result);
        }
        job.setCompletedSteps(total);
        return job;
    }

    private static StepNarrationResponseDTO narration(String stepId, String status) {
        return StepNarrationResponseDTO.builder().stepId(stepId).status(status).narratable(true).build();
    }

    /** Applies the {@code $set}/{@code $unset} of a mocked mongoTemplate update to {@link #stored}. */
    @SuppressWarnings("unchecked")
    private void apply(InvocationOnMock invocation) {
        Query query = invocation.getArgument(0, Query.class);
        Document criteria = query.getQueryObject();
        if (stored == null || !stored.getId().equals(criteria.get("_id"))) {
            return;
        }
        Object expectedStatus = criteria.get("status");
        if (expectedStatus instanceof RecipeAiWorkflowStatus status && stored.getStatus() != status) {
            return; // the conditional write lost against a concurrent change
        }
        Document update = invocation.getArgument(1, Update.class).getUpdateObject();
        Document set = update.get("$set", Document.class);
        if (set != null) {
            set.forEach((field, value) -> {
                switch (field) {
                    case "status" -> stored.setStatus((RecipeAiWorkflowStatus) value);
                    case "generationJobId" -> stored.setGenerationJobId((String) value);
                    case "approvedSnapshot" -> stored.setApprovedSnapshot((RecipeAiWorkflow.ApprovedSnapshot) value);
                    case "visualizationJobs" -> stored.setVisualizationJobs(new ArrayList<>((List<RecipeAiWorkflow.VisualizationJobRef>) value));
                    case "activeKey" -> stored.setActiveKey((String) value);
                    case "completedAt" -> stored.setCompletedAt((Instant) value);
                    case "updatedAt" -> stored.setUpdatedAt((Instant) value);
                    case "downstreamStarting" -> stored.setDownstreamStarting((Boolean) value);
                    case "storyboardVisuals" -> stored.setStoryboardVisuals((Boolean) value);
                    case "storyboardJobId" -> stored.setStoryboardJobId((String) value);
                    case "dismissedAt" -> stored.setDismissedAt((Instant) value);
                    case "modelKeys" -> stored.setModelKeys(new LinkedHashMap<>((Map<String, String>) value));
                    case "overwriteExisting" -> stored.setOverwriteExisting((Boolean) value);
                    default -> { }
                }
            });
        }
        Document unset = update.get("$unset", Document.class);
        if (unset != null) {
            unset.keySet().forEach(field -> {
                switch (field) {
                    case "activeKey" -> stored.setActiveKey(null);
                    case "completedAt" -> stored.setCompletedAt(null);
                    case "dismissedAt" -> stored.setDismissedAt(null);
                    default -> { }
                }
            });
        }
    }
}
