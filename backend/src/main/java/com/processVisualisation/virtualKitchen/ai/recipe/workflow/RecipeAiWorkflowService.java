package com.processVisualisation.virtualKitchen.ai.recipe.workflow;

import com.processVisualisation.virtualKitchen.ai.recipe.BulkAiRun;
import com.processVisualisation.virtualKitchen.ai.platform.analytics.AiAnalyticsRecorder;
import com.processVisualisation.virtualKitchen.ai.platform.preference.AiRunModels;
import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.RecipeProcessGenerationJobRepository;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.RecipeProcessGenerationJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationJobResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.ProcessGenerationMode;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationRequestDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.StepNarrationService;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.dto.StepNarrationResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.RecipeStoryboardJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.RecipeStoryboardRepository;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.StoryboardMode;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.StoryboardProperties;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.dto.RecipeStoryboardResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.RecipeStoryboard;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationService;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.VisualizationJobRepository;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.dto.VisualizationJobResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.model.VisualizationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowStatusResolver.Resolution;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiTaskSelectionDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowCreateRequestDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowEstimateDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflow;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflow.ApprovedProcess;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflow.ApprovedSnapshot;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflow.VisualizationJobRef;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflowStatus;
import com.processVisualisation.virtualKitchen.common.logging.FailureLogger;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeDeletedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeRevisionConflictException;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipe.service.ProcessStepOrder;
import com.processVisualisation.virtualKitchen.recipe.validation.RecipeReadinessEvaluator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * AI Recipe Creation: orchestrates the existing specialised AI services into one user-controlled
 * workflow.
 * <pre>
 *   create ──► RecipeProcessGenerationJobService (PROCESS)          ── result loaded into the editor,
 *                         │                                            the user reviews / edits it
 *                         ▼
 *                 WAITING_FOR_APPROVAL ──approve(saved revision)──┬──► RecipeProcessVisualizationJobService (VISUALS)
 *                                                                 └──► StepNarrationService               (NARRATION)
 * </pre>
 * Approval is the gate: nothing that spends image or TTS credits starts before it, and what starts
 * after it reads the recipe exactly as saved at the approved revision. VISUALS and NARRATION are
 * submitted to their own pools and never wait for each other; credits, model routing, retries and
 * admission limits stay where they always were, inside {@code AiRequestQueueService}.
 * <p>
 * This class does no AI work and runs no threads of its own. Task progress is derived from the
 * underlying jobs on every read ({@link RecipeAiWorkflowStatusResolver}); the workflow record only
 * stores what the jobs can't know — the selection, the approval and the outcome.
 */
@Service
public class RecipeAiWorkflowService {

    private static final Logger log = LoggerFactory.getLogger(RecipeAiWorkflowService.class);

    /** How long a finished, never-dismissed workflow is still shown when its recipe reopens. */
    static final Duration FINISHED_WORKFLOW_TTL = Duration.ofHours(24);

    private final RecipeAiWorkflowRepository workflowRepository;
    private final MongoTemplate mongoTemplate;
    private final RecipeTemplateRepository recipeTemplateRepository;
    private final ProcessRepository processRepository;
    private final RecipeProcessVisualizationService stepSource;
    private final RecipeProcessGenerationJobService generationJobService;
    private final RecipeProcessGenerationJobRepository generationJobRepository;
    private final RecipeProcessVisualizationJobService visualizationJobService;
    private final VisualizationJobRepository visualizationJobRepository;
    private final StepNarrationService narrationService;
    private final RecipeAiWorkflowEstimator estimator;
    private final RecipeAiWorkflowStatusResolver resolver;
    private final RecipeReadinessEvaluator readinessEvaluator = new RecipeReadinessEvaluator();
    private final Clock clock;

    @Autowired
    public RecipeAiWorkflowService(
            RecipeAiWorkflowRepository workflowRepository,
            MongoTemplate mongoTemplate,
            RecipeTemplateRepository recipeTemplateRepository,
            ProcessRepository processRepository,
            RecipeProcessVisualizationService stepSource,
            RecipeProcessGenerationJobService generationJobService,
            RecipeProcessGenerationJobRepository generationJobRepository,
            RecipeProcessVisualizationJobService visualizationJobService,
            VisualizationJobRepository visualizationJobRepository,
            StepNarrationService narrationService,
            RecipeAiWorkflowEstimator estimator,
            RecipeAiWorkflowStatusResolver resolver) {
        this(workflowRepository, mongoTemplate, recipeTemplateRepository, processRepository, stepSource,
                generationJobService, generationJobRepository, visualizationJobService, visualizationJobRepository,
                narrationService, estimator, resolver, Clock.systemUTC());
    }

    RecipeAiWorkflowService(
            RecipeAiWorkflowRepository workflowRepository,
            MongoTemplate mongoTemplate,
            RecipeTemplateRepository recipeTemplateRepository,
            ProcessRepository processRepository,
            RecipeProcessVisualizationService stepSource,
            RecipeProcessGenerationJobService generationJobService,
            RecipeProcessGenerationJobRepository generationJobRepository,
            RecipeProcessVisualizationJobService visualizationJobService,
            VisualizationJobRepository visualizationJobRepository,
            StepNarrationService narrationService,
            RecipeAiWorkflowEstimator estimator,
            RecipeAiWorkflowStatusResolver resolver,
            Clock clock) {
        this.workflowRepository = workflowRepository;
        this.mongoTemplate = mongoTemplate;
        this.recipeTemplateRepository = recipeTemplateRepository;
        this.processRepository = processRepository;
        this.stepSource = stepSource;
        this.generationJobService = generationJobService;
        this.generationJobRepository = generationJobRepository;
        this.visualizationJobService = visualizationJobService;
        this.visualizationJobRepository = visualizationJobRepository;
        this.narrationService = narrationService;
        this.estimator = estimator;
        this.resolver = resolver;
        this.clock = clock;
    }

    /** Checks per-run model choices; null when not injected (tests), and choices then pass through unchecked. */
    private PreferredModelResolver modelChoices;

    /**
     * Visualize (the recipe storyboard), which the VISUALS task runs unless the legacy per-process step visuals are
     * switched back on ({@code ai.storyboard.legacy-step-visuals-enabled}). Null when not injected (tests): the task
     * then runs as step visuals, as before.
     */
    private RecipeStoryboardJobService storyboardJobService;
    private RecipeStoryboardRepository storyboardRepository;
    private StoryboardProperties storyboardProperties;

    @Autowired
    void setStoryboard(RecipeStoryboardJobService storyboardJobService, RecipeStoryboardRepository storyboardRepository,
                       StoryboardProperties storyboardProperties) {
        this.storyboardJobService = storyboardJobService;
        this.storyboardRepository = storyboardRepository;
        this.storyboardProperties = storyboardProperties;
    }

    private boolean visualsAsStoryboard() {
        return storyboardJobService != null && (storyboardProperties == null || !storyboardProperties.isLegacyStepVisualsEnabled());
    }

    @Autowired
    void setModelChoices(PreferredModelResolver modelChoices) {
        this.modelChoices = modelChoices;
    }

    /** The run's model choices without blanks, checked against what users may choose. */
    private Map<String, String> runChoices(Map<String, String> modelKeys) {
        if (modelChoices != null) {
            return modelChoices.validateRunChoices(modelKeys);
        }
        Map<String, String> choices = new LinkedHashMap<>();
        if (modelKeys != null) {
            modelKeys.forEach((capability, key) -> {
                if (key != null && !key.isBlank()) choices.put(capability, key);
            });
        }
        return choices;
    }

    /**
     * The run's model choices with {@code changes} applied, as picked again before approving or retrying: a key
     * replaces the run's choice for its capability, a blank entry clears it (back to the account setting), and a
     * capability not mentioned keeps the run's choice. Null changes nothing.
     */
    private Map<String, String> withRunChoices(Map<String, String> current, Map<String, String> changes) {
        Map<String, String> merged = new LinkedHashMap<>(current != null ? current : Map.of());
        if (changes == null) {
            return merged;
        }
        changes.forEach((capability, key) -> {
            if (key == null || key.isBlank()) merged.remove(capability);
        });
        merged.putAll(runChoices(changes));
        return merged;
    }

    // --- estimate ------------------------------------------------------------------------------

    /**
     * Approximate credits for a selection, before anything is created. With PROCESS selected the
     * step count is an assumed range; otherwise it is the recipe's saved steps that still need work.
     */
    public RecipeAiWorkflowEstimateDTO estimate(Long userId, Long recipeId, RecipeAiTaskSelectionDTO selection) {
        requireOwned(recipeId, userId);
        List<RecipeAiTaskType> tasks = RecipeAiTaskSelection.normalize(selection);
        // A new process has new steps: nothing of it exists yet, so there is nothing to keep or replace.
        RemainingWork work = tasks.contains(RecipeAiTaskType.PROCESS)
                ? new RemainingWork(estimator.assumedStepCounts(), 0, 0)
                : remainingWork(userId, recipeId, savedProcesses(recipeId), selection.isOverwriteExisting(),
                        tasks.contains(RecipeAiTaskType.VISUALS), tasks.contains(RecipeAiTaskType.NARRATION));
        // Priced with the models this run would use.
        try (AiRunModels.Scope ignored = AiRunModels.open(runChoices(selection.getModelKeys()))) {
            return work.describe(estimator.estimate(userId, tasks, work.counts()));
        }
    }

    /** Approximate credits for a complete new recipe (steps, pictures and voice), before the recipe exists. */
    public RecipeAiWorkflowEstimateDTO estimateNewRecipe(Long userId) {
        return estimator.estimate(userId, List.of(RecipeAiTaskType.values()), estimator.assumedStepCounts());
    }

    /**
     * What approving this workflow would cost now: its downstream tasks priced against the recipe's
     * currently saved steps (so edits made during review are reflected).
     */
    public RecipeAiWorkflowEstimateDTO estimateApproval(Long userId, Long recipeId, String workflowId) {
        return estimateApproval(userId, recipeId, workflowId, null, null);
    }

    /**
     * {@link #estimateApproval(Long, Long, String)} priced with the models and the keep-or-replace choice the user is
     * about to approve with ({@code overwriteExisting} null: the run's choice).
     */
    public RecipeAiWorkflowEstimateDTO estimateApproval(Long userId, Long recipeId, String workflowId, Map<String, String> modelKeys,
                                                        Boolean overwriteExisting) {
        RecipeAiWorkflow workflow = findOwned(userId, recipeId, workflowId);
        List<RecipeAiTaskType> downstream = workflow.getSelectedTasks().stream().filter(RecipeAiTaskType::isDownstream).toList();
        boolean overwrite = overwriteExisting != null ? overwriteExisting : workflow.isOverwriteExisting();
        RemainingWork work = remainingWork(userId, recipeId, savedProcesses(recipeId), overwrite,
                downstream.contains(RecipeAiTaskType.VISUALS), downstream.contains(RecipeAiTaskType.NARRATION));
        try (AiRunModels.Scope ignored = AiRunModels.open(withRunChoices(workflow.getModelKeys(), modelKeys))) {
            return work.describe(estimator.estimate(userId, downstream, work.counts()));
        }
    }

    // --- create --------------------------------------------------------------------------------

    /**
     * Starts AI Recipe Creation. With PROCESS selected this starts the existing process generation
     * job (its result is loaded into the editor by the frontend, as before) and the workflow then
     * waits for approval; without it, the workflow waits for approval of the existing process right
     * away. Downstream tasks never start here. A recipe has at most one open workflow: if one is
     * open, it is returned with {@code reused=true}.
     */
    public RecipeAiWorkflowResponseDTO create(Long userId, Long recipeId, RecipeAiWorkflowCreateRequestDTO request) {
        requireOwned(recipeId, userId);
        List<RecipeAiTaskType> tasks = RecipeAiTaskSelection.normalize(request.getSelection());
        Map<String, String> models = runChoices(request.getSelection().getModelKeys());

        Optional<RecipeAiWorkflow> open = findOpen(userId, recipeId);
        if (open.isPresent()) {
            log.info("event=ai_workflow_reused workflowId={} recipeId={}", open.get().getId(), recipeId);
            return toDto(open.get(), resolve(userId, open.get()), true, null);
        }

        boolean needsExistingSteps = !tasks.contains(RecipeAiTaskType.PROCESS);
        boolean hasSteps = needsExistingSteps
                && savedSteps(savedProcesses(recipeId)).values().stream().anyMatch(steps -> !steps.isEmpty());
        RecipeAiTaskSelection.validate(tasks, request.getRecipeText(), hasSteps);
        // "Refine my flow first": the PROCESS task refines the saved flow, and runs (and is approved) before the rest.
        boolean refine = Boolean.TRUE.equals(request.getRefine()) && needsExistingSteps && hasSteps;
        if (refine) {
            List<RecipeAiTaskType> withRefine = new ArrayList<>();
            withRefine.add(RecipeAiTaskType.PROCESS);
            withRefine.addAll(tasks);
            tasks = withRefine;
        }

        Instant now = now();
        RecipeAiWorkflow workflow = new RecipeAiWorkflow();
        workflow.setId(UUID.randomUUID().toString());
        workflow.setRecipeId(recipeId);
        workflow.setUserId(userId);
        workflow.setBulkRunId(BulkAiRun.current());
        workflow.setSelectedTasks(new ArrayList<>(tasks));
        workflow.setModelKeys(models);
        workflow.setOverwriteExisting(request.getSelection().isOverwriteExisting());
        workflow.setRefine(refine);
        workflow.setRecipeText(refine
                ? (StringUtils.hasText(request.getRecipeText()) ? request.getRecipeText().trim() : REFINE_NOTE)
                : tasks.contains(RecipeAiTaskType.PROCESS) ? request.getRecipeText().trim() : null);
        workflow.setStatus(RecipeAiWorkflowStatus.CREATED);
        workflow.setActiveKey(activeKey(recipeId));
        workflow.setCreatedAt(now);
        workflow.setUpdatedAt(now);
        try {
            workflowRepository.insert(workflow);
        } catch (DuplicateKeyException e) {
            // Lost a race with a concurrent start for the same recipe: join the workflow that won.
            RecipeAiWorkflow winner = workflowRepository.findByActiveKey(activeKey(recipeId)).orElseThrow(() -> e);
            return toDto(winner, resolve(userId, winner), true, null);
        }

        RecipeProcessGenerationJobResponseDTO generation = null;
        if (tasks.contains(RecipeAiTaskType.PROCESS)) {
            try {
                generation = startGeneration(userId, workflow);
            } catch (RuntimeException e) {
                // Nothing was started: close the workflow so the recipe isn't blocked by it.
                mongoTemplate.updateFirst(query(where("_id").is(workflow.getId())), new Update()
                        .set("status", RecipeAiWorkflowStatus.FAILED).set("completedAt", now()).set("updatedAt", now())
                        .set("dismissedAt", now()).unset("activeKey"), RecipeAiWorkflow.class);
                throw e;
            }
            workflow.setGenerationJobId(generation.getJobId());
            workflow.setStatus(RecipeAiWorkflowStatus.GENERATING_PROCESS);
        } else {
            workflow.setStatus(RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL);
        }
        Update update = new Update().set("status", workflow.getStatus()).set("updatedAt", now());
        if (workflow.getGenerationJobId() != null) {
            update.set("generationJobId", workflow.getGenerationJobId());
        }
        mongoTemplate.updateFirst(query(where("_id").is(workflow.getId())), update, RecipeAiWorkflow.class);
        log.info("event=ai_workflow_created workflowId={} recipeId={} tasks={} generationJobId={}",
                workflow.getId(), recipeId, tasks, workflow.getGenerationJobId());
        return toDto(workflow, resolve(userId, workflow), false, generation);
    }

    // --- approve -------------------------------------------------------------------------------

    /**
     * The approval gate. Requires the generated process to have reached the editor and the recipe's
     * saved revision to equal {@code approvedRevision} — the revision the editor saved right before
     * the user approved — so the downstream tasks read exactly what the user approved. Records the
     * approved steps, then starts the selected downstream tasks independently.
     *
     * @throws RecipeRevisionConflictException (409) if the recipe was saved again since
     * @throws RecipeAiWorkflowException       (409) if the workflow isn't waiting for approval
     */
    public RecipeAiWorkflowResponseDTO approve(Long userId, Long recipeId, String workflowId, Long approvedRevision) {
        return approve(userId, recipeId, workflowId, approvedRevision, null, null);
    }

    /** {@link #approve(Long, Long, String, Long, Map, Boolean)} keeping the run's keep-or-replace choice. */
    public RecipeAiWorkflowResponseDTO approve(Long userId, Long recipeId, String workflowId, Long approvedRevision,
                                               Map<String, String> modelKeys) {
        return approve(userId, recipeId, workflowId, approvedRevision, modelKeys, null);
    }

    /**
     * {@link #approve(Long, Long, String, Long)} with the models picked again at approval ({@code modelKeys}, see
     * {@link #withRunChoices}); they replace the run's choices for the downstream tasks and anything retried later.
     */
    public RecipeAiWorkflowResponseDTO approve(Long userId, Long recipeId, String workflowId, Long approvedRevision,
                                               Map<String, String> modelKeys, Boolean overwriteExisting) {
        RecipeTemplate recipe = requireOwned(recipeId, userId);
        RecipeAiWorkflow workflow = findOwned(userId, recipeId, workflowId);
        Map<String, String> runModels = withRunChoices(workflow.getModelKeys(), modelKeys);
        boolean overwrite = overwriteExisting != null ? overwriteExisting : workflow.isOverwriteExisting();
        Resolved current = resolve(userId, workflow);
        if (current.status() != RecipeAiWorkflowStatus.WAITING_FOR_APPROVAL) {
            throw RecipeAiWorkflowException.conflict("This AI Recipe Creation is not waiting for approval");
        }
        if (workflow.isSelected(RecipeAiTaskType.PROCESS)) {
            RecipeProcessGenerationJob generation = current.generation();
            if (generation == null || generation.getResultAppliedAt() == null) {
                throw RecipeAiWorkflowException.conflict("The generated recipe process hasn't been loaded into the editor yet");
            }
        }
        long savedRevision = recipe.getProcessRevision() != null ? recipe.getProcessRevision() : 0L;
        if (approvedRevision == null || savedRevision != approvedRevision) {
            throw new RecipeRevisionConflictException(
                    "The recipe changed since you approved it. Let it save, then approve again.");
        }

        List<Process> processes = savedProcesses(recipeId);
        Map<Long, List<String>> steps = savedSteps(processes);
        List<ApprovedProcess> approvedProcesses = processes.stream()
                .filter(process -> !steps.get(process.getId()).isEmpty())
                .map(process -> new ApprovedProcess(process.getId(), process.getName(), steps.get(process.getId())))
                .toList();
        boolean hasDownstream = workflow.getSelectedTasks().stream().anyMatch(RecipeAiTaskType::isDownstream);
        if (hasDownstream && approvedProcesses.isEmpty()) {
            throw RecipeAiWorkflowException.conflict("The recipe process has no steps to create visuals or narration for");
        }
        // Visuals and narration for the whole recipe need its whole structure (preparations used by one connected
        // main process); the editor shows the same blockers before the user can approve.
        if (hasDownstream) {
            RecipeReadinessEvaluator.Readiness readiness = readinessEvaluator.evaluate(processes);
            if (!readiness.ready()) throw RecipeAiWorkflowException.unprocessable(RecipeReadinessEvaluator.summarize(readiness));
        }
        ApprovedSnapshot snapshot = new ApprovedSnapshot(savedRevision, now(), approvedProcesses);

        boolean storyboardVisuals = workflow.isSelected(RecipeAiTaskType.VISUALS) && visualsAsStoryboard();
        // Atomic gate: exactly one approval wins, even if the button is pressed twice. It also records what is about
        // to be started, so a run the server never got to start is recognised as failed and can be tried again.
        RecipeAiWorkflow approved = mongoTemplate.findAndModify(
                query(where("_id").is(workflowId).and("approvedSnapshot").is(null)
                        .and("status").ne(RecipeAiWorkflowStatus.CANCELLED)),
                new Update().set("approvedSnapshot", snapshot)
                        .set("modelKeys", runModels)
                        .set("overwriteExisting", overwrite)
                        .set("status", RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS)
                        .set("storyboardVisuals", storyboardVisuals)
                        .set("downstreamStarting", hasDownstream)
                        .set("updatedAt", now()),
                FindAndModifyOptions.options().returnNew(true),
                RecipeAiWorkflow.class);
        if (approved == null) {
            throw RecipeAiWorkflowException.conflict("This AI Recipe Creation was already approved or discarded");
        }
        log.info("event=ai_workflow_approved workflowId={} recipeId={} revision={} processes={} steps={}",
                workflowId, recipeId, savedRevision, approvedProcesses.size(),
                approvedProcesses.stream().mapToInt(process -> process.getStepIds().size()).sum());

        // Both only submit work to their own pools and return: neither waits for the other.
        if (storyboardVisuals) {
            approved.setStoryboardVisuals(true);
            approved.setStoryboardJobId(startStoryboard(userId, recipeId, workflow.getId(), approved.getModelKeys(),
                    overwrite ? StoryboardMode.REPLACE : StoryboardMode.FILL));
            if (approved.getStoryboardJobId() != null) {
                mongoTemplate.updateFirst(query(where("_id").is(workflowId)), new Update()
                        .set("storyboardJobId", approved.getStoryboardJobId()).set("updatedAt", now()), RecipeAiWorkflow.class);
            }
        } else if (approved.isSelected(RecipeAiTaskType.VISUALS)) {
            approved.setVisualizationJobs(startVisuals(userId, recipeId, workflow.getId(), approved.getModelKeys(), approvedProcesses.stream()
                    .map(ApprovedProcess::getProcessId).toList(), approved.getVisualizationJobs(), overwrite));
            mongoTemplate.updateFirst(query(where("_id").is(workflowId)),
                    new Update().set("visualizationJobs", approved.getVisualizationJobs()).set("updatedAt", now()),
                    RecipeAiWorkflow.class);
        }
        if (approved.isSelected(RecipeAiTaskType.NARRATION)) {
            Map<Long, List<String>> stepsByProcess = new LinkedHashMap<>();
            for (ApprovedProcess process : approvedProcesses) {
                stepsByProcess.put(process.getProcessId(), process.getStepIds());
            }
            startNarration(userId, recipeId, workflow.getId(), approved.getModelKeys(), stepsByProcess, overwrite);
        }
        if (hasDownstream) {
            // Everything that could be started now has its work recorded; whatever has none did not start.
            approved.setDownstreamStarting(false);
            mongoTemplate.updateFirst(query(where("_id").is(workflowId)),
                    new Update().set("downstreamStarting", false).set("updatedAt", now()), RecipeAiWorkflow.class);
        }
        return toDto(approved, resolve(userId, approved), false, null);
    }

    // --- retry ---------------------------------------------------------------------------------

    /**
     * Retries one failed task, and only its failed part: a failed process generation is started
     * again from the stored recipe text; visuals restart only for processes whose job had failures
     * (steps that already have an image are reused by the visualization service, not regenerated);
     * narration is re-requested only for its failed steps (READY narration is never regenerated).
     */
    public RecipeAiWorkflowResponseDTO retryTask(Long userId, Long recipeId, String workflowId, RecipeAiTaskType task) {
        return retryTask(userId, recipeId, workflowId, task, null);
    }

    /**
     * {@link #retryTask(Long, Long, String, RecipeAiTaskType)} with the models picked again for the retry
     * ({@code modelKeys}, see {@link #withRunChoices}); they become the run's choices from here on.
     */
    public RecipeAiWorkflowResponseDTO retryTask(Long userId, Long recipeId, String workflowId, RecipeAiTaskType task,
                                                 Map<String, String> modelKeys) {
        requireOwned(recipeId, userId);
        RecipeAiWorkflow workflow = findOwned(userId, recipeId, workflowId);
        Map<String, String> runModels = withRunChoices(workflow.getModelKeys(), modelKeys);
        Resolved current = resolve(userId, workflow);
        RecipeAiWorkflowResponseDTO.TaskDTO taskState = current.task(task);
        if (!workflow.isSelected(task) || !taskState.isRetryable()) {
            throw RecipeAiWorkflowException.conflict("Only a failed task can be retried");
        }
        if (task == RecipeAiTaskType.NARRATION && taskState.getRetryAfter() != null && taskState.getRetryAfter().isAfter(now())) {
            throw RecipeAiWorkflowException.conflict("Narration failed moments ago; try again in a few seconds");
        }
        boolean reopened = reopen(workflow);
        workflow.setModelKeys(runModels);
        try {
            return startAgain(userId, recipeId, workflow, task, runModels);
        } catch (RuntimeException e) {
            // Nothing was started: the finished run must not keep the recipe's slot, or no new one could begin.
            if (reopened) releaseSlot(workflow);
            throw e;
        }
    }

    private RecipeAiWorkflowResponseDTO startAgain(Long userId, Long recipeId, RecipeAiWorkflow workflow, RecipeAiTaskType task,
                                                   Map<String, String> runModels) {
        String workflowId = workflow.getId();
        RecipeProcessGenerationJobResponseDTO generation = null;
        Update update = new Update().set("updatedAt", now()).set("modelKeys", runModels).unset("completedAt");
        switch (task) {
            case PROCESS -> {
                generation = startGeneration(userId, workflow);
                workflow.setGenerationJobId(generation.getJobId());
                workflow.setStatus(RecipeAiWorkflowStatus.GENERATING_PROCESS);
                update.set("generationJobId", generation.getJobId()).set("status", RecipeAiWorkflowStatus.GENERATING_PROCESS);
            }
            case VISUALS -> {
                if (workflow.isStoryboardVisuals()) {
                    // FILL continues a failed storyboard from the stage it stopped at; nothing drawn is replaced.
                    String storyboardId = startStoryboard(userId, recipeId, workflow.getId(), workflow.getModelKeys(), StoryboardMode.FILL);
                    workflow.setStoryboardJobId(storyboardId);
                    workflow.setStatus(RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS);
                    update.set("status", workflow.getStatus());
                    if (storyboardId != null) update.set("storyboardJobId", storyboardId);
                    break;
                }
                Map<String, VisualizationJob> jobs = visualizationJobs(workflow);
                Map<Long, String> jobIds = new HashMap<>();
                workflow.getVisualizationJobs().forEach(ref -> jobIds.put(ref.getProcessId(), ref.getJobId()));
                // Including approved processes no job was ever recorded for.
                List<Long> toRestart = workflow.getApprovedSnapshot().getProcesses().stream()
                        .map(ApprovedProcess::getProcessId)
                        .filter(processId -> needsVisualsRetry(jobs.get(jobIds.get(processId))))
                        .toList();
                // Retries only redo what failed: images that were drawn are kept, whatever the run chose.
                workflow.setVisualizationJobs(startVisuals(userId, recipeId, workflow.getId(), workflow.getModelKeys(), toRestart,
                        workflow.getVisualizationJobs(), false));
                workflow.setStatus(RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS);
                update.set("visualizationJobs", workflow.getVisualizationJobs()).set("status", workflow.getStatus());
            }
            case NARRATION -> {
                Map<String, StepNarrationResponseDTO> narrations = narrations(userId, workflow);
                Map<Long, List<String>> failedByProcess = new LinkedHashMap<>();
                for (ApprovedProcess process : workflow.getApprovedSnapshot().getProcesses()) {
                    List<String> failed = process.getStepIds().stream()
                            .filter(stepId -> isFailedNarration(narrations.get(stepId)))
                            .toList();
                    if (!failed.isEmpty()) {
                        failedByProcess.put(process.getProcessId(), failed);
                    }
                }
                if (!failedByProcess.isEmpty()) {
                    startNarration(userId, recipeId, workflow.getId(), workflow.getModelKeys(), failedByProcess, false);
                }
                workflow.setStatus(RecipeAiWorkflowStatus.RUNNING_DOWNSTREAM_TASKS);
                update.set("status", workflow.getStatus());
            }
        }
        mongoTemplate.updateFirst(query(where("_id").is(workflowId)), update, RecipeAiWorkflow.class);
        log.info("event=ai_workflow_task_retried workflowId={} recipeId={} task={}", workflowId, recipeId, task);
        return toDto(workflow, resolve(userId, workflow), false, generation);
    }

    // --- discard / dismiss / read ----------------------------------------------------------------

    /**
     * Discards a workflow that is waiting for approval. This is the only cancellation offered: no
     * AI work is running at that point, so nothing keeps going behind the user's back. Running AI
     * calls can't be interrupted, so a workflow that is generating or past approval can't be discarded.
     */
    public RecipeAiWorkflowResponseDTO discard(Long userId, Long recipeId, String workflowId) {
        requireOwned(recipeId, userId);
        RecipeAiWorkflow workflow = findOwned(userId, recipeId, workflowId);
        if (!resolve(userId, workflow).cancellable()) {
            throw RecipeAiWorkflowException.conflict("Running AI tasks can't be cancelled; they will finish on their own");
        }
        RecipeAiWorkflow discarded = mongoTemplate.findAndModify(
                query(where("_id").is(workflowId).and("approvedSnapshot").is(null)),
                new Update().set("status", RecipeAiWorkflowStatus.CANCELLED).set("completedAt", now())
                        .set("updatedAt", now()).unset("activeKey"),
                FindAndModifyOptions.options().returnNew(true),
                RecipeAiWorkflow.class);
        if (discarded == null) {
            throw RecipeAiWorkflowException.conflict("This AI Recipe Creation was already approved");
        }
        log.info("event=ai_workflow_discarded workflowId={} recipeId={}", workflowId, recipeId);
        return toDto(discarded, resolve(userId, discarded), false, null);
    }

    /** Hides a finished workflow's summary, so it isn't shown again when the recipe reopens. */
    public void dismiss(Long userId, Long recipeId, String workflowId) {
        RecipeAiWorkflow workflow = findOwned(userId, recipeId, workflowId);
        if (!refresh(userId, workflow).status().isTerminal()) {
            throw RecipeAiWorkflowException.conflict("Only a finished AI Recipe Creation can be dismissed");
        }
        mongoTemplate.updateFirst(query(where("_id").is(workflowId)),
                new Update().set("dismissedAt", now()).set("updatedAt", now()), RecipeAiWorkflow.class);
    }

    public RecipeAiWorkflowResponseDTO getStatus(Long userId, Long recipeId, String workflowId) {
        RecipeAiWorkflow workflow = findOwned(userId, recipeId, workflowId);
        return toDto(workflow, refresh(userId, workflow), false, null);
    }

    /**
     * The workflow the editor should attach to when the recipe opens: the open one, else the newest
     * recently finished one the user hasn't dismissed (so its outcome and retry buttons are shown).
     */
    public Optional<RecipeAiWorkflowResponseDTO> findCurrent(Long userId, Long recipeId) {
        Optional<RecipeAiWorkflow> workflow = workflowRepository.findByActiveKey(activeKey(recipeId))
                .filter(found -> Objects.equals(found.getUserId(), userId));
        if (workflow.isEmpty()) {
            Instant cutoff = now().minus(FINISHED_WORKFLOW_TTL);
            workflow = workflowRepository.findFirstByRecipeIdAndUserIdAndDismissedAtIsNullOrderByCreatedAtDesc(recipeId, userId)
                    .filter(found -> found.getCompletedAt() == null || found.getCompletedAt().isAfter(cutoff))
                    .filter(found -> found.getStatus() != RecipeAiWorkflowStatus.CANCELLED);
        }
        return workflow.map(found -> toDto(found, refresh(userId, found), false, null));
    }

    /**
     * The recipes the user's open workflows (running, or waiting for their check) belong to, newest run first. Those of
     * a bulk run are left out: it goes on without them, and has its own page.
     */
    public List<Long> findOpenRecipeIds(Long userId) {
        List<Long> open = workflowRepository.findTop10ByUserIdAndActiveKeyNotNullAndBulkRunIdIsNullOrderByCreatedAtDesc(userId).stream()
                .map(RecipeAiWorkflow::getRecipeId)
                .toList();
        if (open.isEmpty()) return open;
        Set<Long> existing = recipeTemplateRepository.findAllById(open).stream().map(RecipeTemplate::getId).collect(Collectors.toSet());
        List<Long> gone = open.stream().filter(recipeId -> !existing.contains(recipeId)).toList();
        if (!gone.isEmpty()) closeRunsOf(gone);
        return open.stream().filter(existing::contains).toList();
    }

    /** Ends the open runs of deleted recipes: nobody can open the recipe any more to check or discard them. */
    @EventListener
    public void onRecipesDeleted(RecipeDeletedEvent event) {
        try {
            closeRunsOf(event.recipeIds());
        } catch (RuntimeException e) {
            // The recipe is gone already; findOpenRecipeIds closes what is left over.
            FailureLogger.logFailure(log, "ai_workflow_close_failed", e, "recipeIds=" + event.recipeIds());
        }
    }

    private void closeRunsOf(List<Long> recipeIds) {
        for (RecipeAiWorkflow workflow : workflowRepository.findByRecipeIdInAndActiveKeyNotNull(recipeIds)) {
            mongoTemplate.updateFirst(query(where("_id").is(workflow.getId())),
                    new Update().set("status", RecipeAiWorkflowStatus.CANCELLED).set("completedAt", now())
                            .set("dismissedAt", now()).set("updatedAt", now()).unset("activeKey"),
                    RecipeAiWorkflow.class);
            log.info("event=ai_workflow_closed reason=recipe_deleted workflowId={} recipeId={}", workflow.getId(), workflow.getRecipeId());
        }
    }

    // --- internals -----------------------------------------------------------------------------

    private RecipeProcessGenerationJobResponseDTO startGeneration(Long userId, RecipeAiWorkflow workflow) {
        // A per-attempt idempotency key, so a retry is a new generation but a double submit isn't.
        String clientRequestId = "wf-" + workflow.getId() + "-" + UUID.randomUUID();
        RecipeProcessGenerationJobResponseDTO job;
        // Tags the job's AI requests with this workflow (the MDC travels with the job onto its pool threads).
        try (MDC.MDCCloseable ignored = MDC.putCloseable(AiAnalyticsRecorder.WORKFLOW_ID_MDC, workflow.getId());
             AiRunModels.Scope models = AiRunModels.open(workflow.getModelKeys())) {
            RecipeProcessGenerationRequestDTO request = new RecipeProcessGenerationRequestDTO(workflow.getRecipeText(), clientRequestId);
            if (workflow.isRefine()) request.setMode(ProcessGenerationMode.REFINE);
            job = generationJobService.startJob(userId, workflow.getRecipeId(), request);
        }
        if (job.isReused() && "EDIT".equals(job.getMode())) {
            throw RecipeAiWorkflowException.conflict("An AI edit is still running for this recipe. Try again once it finishes.");
        }
        return job;
    }

    /**
     * Starts (or joins) a visualization job per process. A process whose job can't be started is
     * recorded without a job id, so its steps count as failed and a retry starts it again.
     */
    private List<VisualizationJobRef> startVisuals(Long userId, Long recipeId, String workflowId, Map<String, String> modelKeys,
                                                   List<Long> processIds, List<VisualizationJobRef> existing,
                                                   boolean overwriteExisting) {
        Map<Long, VisualizationJobRef> refs = new LinkedHashMap<>();
        for (VisualizationJobRef ref : existing) {
            refs.put(ref.getProcessId(), ref);
        }
        for (Long processId : processIds) {
            String jobId = null;
            try {
                try (MDC.MDCCloseable ignored = MDC.putCloseable(AiAnalyticsRecorder.WORKFLOW_ID_MDC, workflowId);
                     AiRunModels.Scope models = AiRunModels.open(modelKeys)) {
                    // Same prompt scope for every process started here: their image prompts are written in one call.
                    jobId = (overwriteExisting
                            ? visualizationJobService.startJob(userId, recipeId, processId, processIds, true)
                            : visualizationJobService.startJob(userId, recipeId, processId, processIds)).getJobId();
                }
            } catch (RuntimeException e) {
                FailureLogger.logFailure(log, "ai_workflow_visuals_start_failed", e,
                        "recipeId=" + recipeId + " processId=" + processId);
            }
            refs.put(processId, new VisualizationJobRef(processId, jobId));
        }
        return new ArrayList<>(refs.values());
    }

    /** Starts (or joins) the recipe's storyboard; null when it can't be started (the task then reports a failure). */
    private String startStoryboard(Long userId, Long recipeId, String workflowId, Map<String, String> modelKeys, StoryboardMode mode) {
        try (MDC.MDCCloseable ignored = MDC.putCloseable(AiAnalyticsRecorder.WORKFLOW_ID_MDC, workflowId);
             AiRunModels.Scope models = AiRunModels.open(modelKeys)) {
            return storyboardJobService.startJob(userId, recipeId, mode).getJobId();
        } catch (RuntimeException e) {
            FailureLogger.logFailure(log, "ai_workflow_storyboard_start_failed", e, "recipeId=" + recipeId + " mode=" + mode);
            return null;
        }
    }

    /**
     * Starts narration for every process of the run as ONE narration run: the steps of all processes share one
     * credit bundle (one charge per recipe when {@code speechStepsPerCharge} is 0), not one bundle per process.
     * The batch is declared last so it closes (and submits) while the workflow id and run models are still in scope.
     */
    private void startNarration(Long userId, Long recipeId, String workflowId, Map<String, String> modelKeys,
                                Map<Long, List<String>> stepIdsByProcess, boolean overwriteExisting) {
        try (MDC.MDCCloseable ignored = MDC.putCloseable(AiAnalyticsRecorder.WORKFLOW_ID_MDC, workflowId);
             AiRunModels.Scope models = AiRunModels.open(modelKeys);
             StepNarrationService.NarrationBatch batch = narrationService.openBatch(userId)) {
            stepIdsByProcess.forEach((processId, stepIds) -> {
                try {
                    if (overwriteExisting) {
                        narrationService.ensureAll(userId, recipeId, processId, stepIds, true);
                    } else {
                        narrationService.ensureAll(userId, recipeId, processId, stepIds);
                    }
                } catch (RuntimeException e) {
                    // The steps stay NOT_GENERATED and are reported as failed, so the user can retry them.
                    FailureLogger.logFailure(log, "ai_workflow_narration_start_failed", e,
                            "recipeId=" + recipeId + " processId=" + processId);
                }
            });
        } catch (RuntimeException e) {
            FailureLogger.logFailure(log, "ai_workflow_narration_start_failed", e,
                    "recipeId=" + recipeId + " processes=" + stepIdsByProcess.keySet());
        }
    }

    private static boolean needsVisualsRetry(VisualizationJob job) {
        if (job == null) {
            return true;
        }
        return switch (job.getStatus()) {
            case FAILED, COMPLETED_WITH_ERRORS -> true;
            default -> false;
        };
    }

    private static boolean isFailedNarration(StepNarrationResponseDTO narration) {
        return narration != null && narration.isNarratable()
                && ("FAILED".equals(narration.getStatus()) || "NOT_GENERATED".equals(narration.getStatus()));
    }

    /** Re-acquires the recipe's open-workflow slot for a retry of a finished workflow; false when it still has it. */
    private boolean reopen(RecipeAiWorkflow workflow) {
        if (workflow.getActiveKey() != null) {
            return false;
        }
        String key = activeKey(workflow.getRecipeId());
        try {
            mongoTemplate.updateFirst(query(where("_id").is(workflow.getId())),
                    new Update().set("activeKey", key).set("updatedAt", now()).unset("dismissedAt"), RecipeAiWorkflow.class);
        } catch (DuplicateKeyException e) {
            throw RecipeAiWorkflowException.conflict("Another AI Recipe Creation is in progress for this recipe");
        }
        workflow.setActiveKey(key);
        return true;
    }

    private void releaseSlot(RecipeAiWorkflow workflow) {
        mongoTemplate.updateFirst(query(where("_id").is(workflow.getId())),
                new Update().unset("activeKey").set("updatedAt", now()), RecipeAiWorkflow.class);
        workflow.setActiveKey(null);
    }

    /**
     * Resolves the workflow and records a status change (moving to approval, reaching the end) on
     * the stored record. The write is conditional on the status it was read with, so it can never
     * undo a concurrent approval or discard.
     */
    private Resolved refresh(Long userId, RecipeAiWorkflow workflow) {
        Resolved resolution = resolve(userId, workflow);
        RecipeAiWorkflowStatus previous = workflow.getStatus();
        if (resolution.status() != previous) {
            Update update = new Update().set("status", resolution.status()).set("updatedAt", now());
            if (resolution.status().isTerminal()) {
                update.set("completedAt", now()).unset("activeKey");
            }
            mongoTemplate.updateFirst(query(where("_id").is(workflow.getId()).and("status").is(previous)),
                    update, RecipeAiWorkflow.class);
            log.info("event=ai_workflow_status_changed workflowId={} from={} to={}",
                    workflow.getId(), previous, resolution.status());
            workflow.setStatus(resolution.status());
        }
        return resolution;
    }

    /** A workflow's state with the jobs it was read from, so an answer needs each of them only once. */
    private record Resolved(Resolution state, RecipeProcessGenerationJob generation, RecipeStoryboard storyboard) {

        RecipeAiWorkflowStatus status() {
            return state.status();
        }

        boolean cancellable() {
            return state.cancellable();
        }

        RecipeAiWorkflowResponseDTO.TaskDTO task(RecipeAiTaskType type) {
            return state.task(type);
        }
    }

    private Resolved resolve(Long userId, RecipeAiWorkflow workflow) {
        boolean approved = workflow.getApprovedSnapshot() != null;
        RecipeProcessGenerationJob generation = generationJob(workflow);
        RecipeStoryboard storyboard = storyboardOf(workflow);
        return new Resolved(resolver.resolve(new RecipeAiWorkflowStatusResolver.Inputs(
                workflow,
                generation,
                approved && workflow.isSelected(RecipeAiTaskType.VISUALS) ? visualizationJobs(workflow) : Map.of(),
                approved && workflow.isSelected(RecipeAiTaskType.NARRATION) ? narrations(userId, workflow) : Map.of(),
                now(),
                storyboard)), generation, storyboard);
    }

    private Optional<RecipeAiWorkflow> findOpen(Long userId, Long recipeId) {
        Optional<RecipeAiWorkflow> open = workflowRepository.findByActiveKey(activeKey(recipeId));
        if (open.isEmpty()) {
            return open;
        }
        // An open workflow that has in fact finished is closed here instead of blocking a new one.
        RecipeAiWorkflow workflow = open.get();
        RecipeAiWorkflowStatus stored = workflow.getStatus();
        if (!refresh(userId, workflow).status().isTerminal()) return open;
        if (stored.isTerminal()) {
            // Finished, and still in the way: a retry is being started this moment (join it), or one never got that far.
            Instant touched = workflow.getUpdatedAt();
            if (touched != null && now().isBefore(touched.plus(RecipeAiWorkflowStatusResolver.START_GRACE))) return open;
            releaseSlot(workflow);
        }
        return Optional.empty();
    }

    private RecipeProcessGenerationJob generationJob(RecipeAiWorkflow workflow) {
        return workflow.getGenerationJobId() == null ? null
                : generationJobRepository.findStateById(workflow.getGenerationJobId()).orElse(null);
    }

    private RecipeStoryboard storyboardOf(RecipeAiWorkflow workflow) {
        return workflow.getStoryboardJobId() == null || storyboardRepository == null ? null
                : storyboardRepository.findById(workflow.getStoryboardJobId()).orElse(null);
    }

    private Map<String, VisualizationJob> visualizationJobs(RecipeAiWorkflow workflow) {
        List<String> ids = workflow.getVisualizationJobs().stream()
                .map(VisualizationJobRef::getJobId).filter(Objects::nonNull).toList();
        Map<String, VisualizationJob> jobs = new HashMap<>();
        if (!ids.isEmpty()) {
            visualizationJobRepository.findAllById(ids).forEach(job -> jobs.put(job.getId(), job));
        }
        return jobs;
    }

    /** Narration state of the approved steps that still exist, by step id. */
    private Map<String, StepNarrationResponseDTO> narrations(Long userId, RecipeAiWorkflow workflow) {
        Map<String, StepNarrationResponseDTO> byStep = new HashMap<>();
        // A process or step deleted after the approval isn't listed: it no longer counts.
        Map<Long, List<StepNarrationResponseDTO>> byProcess =
                narrationService.listAll(workflow.getRecipeId(), savedProcesses(workflow.getRecipeId()));
        for (ApprovedProcess process : workflow.getApprovedSnapshot().getProcesses()) {
            Set<String> approvedIds = new HashSet<>(process.getStepIds());
            byProcess.getOrDefault(process.getProcessId(), List.of()).stream()
                    .filter(narration -> approvedIds.contains(narration.getStepId()))
                    .forEach(narration -> byStep.put(narration.getStepId(), narration));
        }
        return byStep;
    }

    /** The recipe's saved processes, MAIN first. */
    private List<Process> savedProcesses(Long recipeId) {
        return processRepository.findByRecipeId(recipeId).stream()
                .sorted(Comparator.comparing((Process process) -> process.getType() == null ? 1 : process.getType().ordinal())
                        .thenComparing(Process::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** STEP node ids per process, in step order. */
    private static Map<Long, List<String>> savedSteps(List<Process> processes) {
        Map<Long, List<String>> steps = new LinkedHashMap<>();
        processes.forEach(process -> steps.put(process.getId(),
                ProcessStepOrder.orderedSteps(process).stream().map(Process.ProcessNode::getId).toList()));
        return steps;
    }

    /**
     * What a run on the saved steps would still generate, and so pay for: image calls still needed
     * ({@link RecipeProcessVisualizationService#missingImageCalls}) and steps without usable narration; and what the
     * steps already have. With {@code overwrite}, existing images and narration are generated again, so every step
     * counts (the scene anchor is always kept). A storyboard is drawn again as a whole once the recipe has changed,
     * even when every step still has its old image.
     *
     * @param withVisuals   count the images (else zero)
     * @param withNarration count the narration (else zero)
     */
    private RemainingWork remainingWork(Long userId, Long recipeId, List<Process> processes, boolean overwrite,
                                        boolean withVisuals, boolean withNarration) {
        int visual = 0;
        int narration = 0;
        int existingImages = 0;
        int existingNarrations = 0;
        if (withVisuals) {
            for (Process process : processes) {
                Set<String> withImage = new HashSet<>();
                process.getNodes().stream()
                        .filter(node -> hasImage(node.getData()))
                        .forEach(node -> withImage.add(node.getId()));
                existingImages += withImage.size();
                // A storyboard is one image, whatever the number of steps: it only matters whether one is missing.
                // Else image calls, not steps: Preparation steps can share one panel image and look-alike steps reuse one.
                visual += visualsAsStoryboard()
                        ? (int) ProcessStepOrder.orderedSteps(process).stream()
                                .filter(node -> overwrite || !withImage.contains(node.getId())).count()
                        : stepSource.missingImageCalls(recipeId, process, overwrite ? Set.of() : withImage);
            }
            if (visual == 0 && existingImages > 0 && storyboardOutdated(userId, recipeId)) {
                visual = 1;
            }
        }
        if (withNarration) {
            for (List<StepNarrationResponseDTO> listed : narrationService.listAll(recipeId, processes).values()) {
                List<StepNarrationResponseDTO> narrations = listed.stream().filter(StepNarrationResponseDTO::isNarratable).toList();
                int ready = (int) narrations.stream().filter(dto -> "READY".equals(dto.getStatus())).count();
                existingNarrations += ready;
                narration += overwrite ? narrations.size() : narrations.size() - ready;
            }
        }
        boolean sceneImageNeeded = withVisuals && !visualsAsStoryboard() && stepSource.findScene(recipeId)
                .map(scene -> scene.getImageUrl() == null || scene.getImageUrl().isBlank())
                .orElse(true);
        return new RemainingWork(RecipeAiWorkflowEstimator.StepCounts.exact(visual, narration, sceneImageNeeded),
                existingImages, existingNarrations);
    }

    private boolean storyboardOutdated(Long userId, Long recipeId) {
        return visualsAsStoryboard()
                && storyboardJobService.findLatest(userId, recipeId).map(RecipeStoryboardResponseDTO::isOutdated).orElse(false);
    }

    /** {@link #remainingWork}'s result: the counts to price, and how many steps already have an image or narration. */
    private record RemainingWork(RecipeAiWorkflowEstimator.StepCounts counts, int existingImages, int existingNarrations) {

        /** The estimate, told what already exists (so the UI only offers "keep or replace" when there is something). */
        RecipeAiWorkflowEstimateDTO describe(RecipeAiWorkflowEstimateDTO estimate) {
            estimate.setExistingImages(existingImages);
            estimate.setExistingNarrations(existingNarrations);
            return estimate;
        }
    }

    /** A step has an image when the visualization service wrote one (flat) or the editor kept one (nested). */
    @SuppressWarnings("unchecked")
    static boolean hasImage(Map<String, Object> data) {
        if (data == null) {
            return false;
        }
        if (data.get("imageUrl") instanceof String url && StringUtils.hasText(url)) {
            return true;
        }
        return data.get("visualization") instanceof Map<?, ?> nested
                && ((Map<String, Object>) nested).get("imageUrl") instanceof String url && StringUtils.hasText(url);
    }

    private RecipeTemplate requireOwned(Long recipeId, Long userId) {
        RecipeTemplate recipe = recipeTemplateRepository.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        if (userId == null || !userId.equals(recipe.getCreatedBy())) {
            throw new RecipeAccessDeniedException("You do not have permission to modify this recipe");
        }
        return recipe;
    }

    private RecipeAiWorkflow findOwned(Long userId, Long recipeId, String workflowId) {
        // A workflow of another user or recipe is reported exactly like a missing one.
        return workflowRepository.findById(workflowId)
                .filter(found -> Objects.equals(found.getUserId(), userId) && Objects.equals(found.getRecipeId(), recipeId))
                .orElseThrow(() -> new NoSuchElementException("AI Recipe Creation not found: " + workflowId));
    }

    /** What a refine is asked when the cook gave no note of their own. */
    static final String REFINE_NOTE = "Refine my flow: fix tagging, summaries, titles and the Preparation/main split.";

    static String activeKey(Long recipeId) {
        return "wf:" + recipeId;
    }

    private RecipeAiWorkflowResponseDTO toDto(RecipeAiWorkflow workflow, Resolved resolved, boolean reused,
                                              RecipeProcessGenerationJobResponseDTO generation) {
        Resolution resolution = resolved.state();
        RecipeProcessGenerationJob generationJob = resolved.generation();
        // One query for all of the workflow's visualization jobs (this runs on every status poll).
        List<String> visualizationJobIds = workflow.getVisualizationJobs().stream()
                .map(VisualizationJobRef::getJobId).filter(Objects::nonNull).toList();
        Map<String, VisualizationJobResponseDTO> jobStatuses = visualizationJobIds.isEmpty() ? Map.of()
                : visualizationJobService.getJobStatuses(workflow.getUserId(), workflow.getRecipeId(), visualizationJobIds);
        List<VisualizationJobResponseDTO> visualizationJobs = workflow.getVisualizationJobs().stream()
                .filter(ref -> ref.getJobId() != null)
                .map(ref -> {
                    VisualizationJobResponseDTO status = jobStatuses.get(ref.getJobId());
                    // Same rule as getJobStatus: the job must also belong to the process the workflow recorded.
                    return status != null && Objects.equals(status.getProcessId(), ref.getProcessId()) ? status : null;
                })
                .filter(Objects::nonNull)
                .toList();
        return RecipeAiWorkflowResponseDTO.builder()
                .workflowId(workflow.getId())
                .recipeId(workflow.getRecipeId())
                .status(resolution.status())
                .selectedTasks(workflow.getSelectedTasks())
                .tasks(resolution.tasks())
                .progressPercent(resolution.progressPercent())
                .cancellable(resolution.cancellable())
                .generationJobId(workflow.getGenerationJobId())
                .generationApplied(generationJob != null && generationJob.getResultAppliedAt() != null)
                .generation(generation)
                .visualizationJobs(visualizationJobs)
                .storyboardJob(resolved.storyboard() == null ? null : RecipeStoryboardJobService.statusOf(resolved.storyboard()))
                .approvedRevision(workflow.getApprovedSnapshot() != null ? workflow.getApprovedSnapshot().getRevision() : null)
                .approvedAt(workflow.getApprovedSnapshot() != null ? workflow.getApprovedSnapshot().getApprovedAt() : null)
                .createdAt(workflow.getCreatedAt())
                .completedAt(workflow.getCompletedAt())
                .modelKeys(workflow.getModelKeys() != null ? new LinkedHashMap<>(workflow.getModelKeys()) : new LinkedHashMap<>())
                .overwriteExisting(workflow.isOverwriteExisting())
                .refine(workflow.isRefine())
                .reused(reused)
                .build();
    }

    private Instant now() {
        return Instant.now(clock);
    }
}
