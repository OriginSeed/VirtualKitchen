package com.processVisualisation.virtualKitchen.recipe.validation;

import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.Process.ProcessEdge;
import com.processVisualisation.virtualKitchen.recipe.model.Process.ProcessNode;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessType;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates a {@link Process} before it is persisted. A process is always a
 * single, self-contained graph of STEP/CONDITION nodes — it never embeds
 * another process as a node — so this only checks structural integrity of
 * its own node/edge graph (unique/known ids, per-kind required data) plus
 * two cross-document rules: {@code recipeId} must resolve to an existing
 * recipe, and a recipe may have at most one MAIN process. A STEP's Action On
 * references to ingredients/subprocesses live inside its opaque {@code data}
 * field bag and are a frontend concern, not validated here (the same way an
 * ingredientId was never cross-checked against the ingredient catalog).
 * <p>
 * The one exception is Action On <em>step-output</em> references
 * ({@code data.step.actionOn.steps[].stepId}), because they point at other nodes of this same
 * graph: each must name an existing STEP (not a CONDITION, not itself).
 */
@Component
public class ProcessValidator {

    private final ProcessRepository processRepository;
    private final RecipeTemplateRepository recipeTemplateRepository;

    public ProcessValidator(ProcessRepository processRepository, RecipeTemplateRepository recipeTemplateRepository) {
        this.processRepository = processRepository;
        this.recipeTemplateRepository = recipeTemplateRepository;
    }

    /**
     * Validates a process, collecting every structural error found rather
     * than failing fast on the first one.
     *
     * @param process the process to validate
     * @return a result indicating whether the process is valid and, if not, the list of errors
     */
    public ProcessValidationResult validate(Process process) {
        List<String> errors = new ArrayList<>();
        if (process == null) {
            errors.add("process is required");
            return new ProcessValidationResult(false, errors);
        }

        validateRecipeOwnership(process, errors);
        validateGraph(process, errors);
        if (process.getType() == ProcessType.MAIN && process.getRecipeId() != null) {
            validateSingleMainProcess(process,
                    processRepository.findByRecipeIdAndType(process.getRecipeId(), ProcessType.MAIN), errors);
        }
        return new ProcessValidationResult(errors.isEmpty(), errors);
    }

    /**
     * The same checks for a caller that has already loaded the recipe, without reading anything again.
     *
     * @param recipeProcesses every process the recipe has now
     * @throws ProcessValidationException if the process is invalid, with every error joined into the message
     */
    public void validateOrThrow(Process process, Collection<Process> recipeProcesses) {
        List<String> errors = new ArrayList<>();
        validateGraph(process, errors);
        validateSingleMainProcess(process, recipeProcesses, errors);
        throwIfAny(errors);
    }

    private void validateGraph(Process process, List<String> errors) {
        Set<String> nodeIds = validateNodes(process, errors);
        validateEdges(process, nodeIds, errors);
        validateStepOutputReferences(process, errors);
    }

    /**
     * Convenience wrapper around {@link #validate(Process)} that throws
     * instead of returning a result, for callers that just want to reject
     * an invalid process outright.
     *
     * @param process the process to validate
     * @throws ProcessValidationException if the process is invalid, with every error joined into the message
     */
    public void validateOrThrow(Process process) {
        throwIfAny(validate(process).getErrors());
    }

    private static void throwIfAny(List<String> errors) {
        if (!errors.isEmpty()) {
            throw new ProcessValidationException(String.join("; ", errors));
        }
    }

    private void validateRecipeOwnership(Process process, List<String> errors) {
        if (process.getRecipeId() == null) {
            errors.add("process.recipeId is required");
            return;
        }

        if (recipeTemplateRepository.findById(process.getRecipeId()).isEmpty()) {
            errors.add("process.recipeId references an unknown recipe: " + process.getRecipeId());
        }
    }

    private Set<String> validateNodes(Process process, List<String> errors) {
        Set<String> nodeIds = new HashSet<>();
        List<ProcessNode> nodes = process.getNodes() == null ? List.of() : process.getNodes();

        for (int i = 0; i < nodes.size(); i++) {
            ProcessNode node = nodes.get(i);
            if (node == null) {
                errors.add("node[" + i + "] is null");
                continue;
            }

            if (isBlank(node.getId())) {
                errors.add("node[" + i + "].id is required");
            } else if (!nodeIds.add(node.getId())) {
                errors.add("duplicate node id: " + node.getId());
            }

            validateNodeKind(node, i, errors);
        }

        return nodeIds;
    }

    private void validateNodeKind(ProcessNode node, int index, List<String> errors) {
        ProcessNodeKind kind = node.getKind();
        if (kind == null) {
            errors.add("node[" + index + "].kind is required");
            return;
        }

        switch (kind) {
            case STEP -> {
                if (isEmptyData(node.getData())) {
                    errors.add("node[" + index + "] (" + node.getId() + ") is a STEP but has no step data");
                }
            }
            case CONDITION -> {
                if (isEmptyData(node.getData())) {
                    errors.add("node[" + index + "] (" + node.getId() + ") is a CONDITION but has no condition data");
                }
            }
        }
    }

    private void validateEdges(Process process, Set<String> nodeIds, List<String> errors) {
        List<ProcessEdge> edges = process.getEdges() == null ? List.of() : process.getEdges();
        Set<String> edgeIds = new HashSet<>();

        for (int i = 0; i < edges.size(); i++) {
            ProcessEdge edge = edges.get(i);
            if (edge == null) {
                errors.add("edge[" + i + "] is null");
                continue;
            }

            if (!isBlank(edge.getId()) && !edgeIds.add(edge.getId())) {
                errors.add("duplicate edge id: " + edge.getId());
            }

            if (isBlank(edge.getSource())) {
                errors.add("edge[" + i + "].source is required");
            } else if (!nodeIds.contains(edge.getSource())) {
                errors.add("edge[" + i + "].source references unknown node: " + edge.getSource());
            }

            if (isBlank(edge.getTarget())) {
                errors.add("edge[" + i + "].target is required");
            } else if (!nodeIds.contains(edge.getTarget())) {
                errors.add("edge[" + i + "].target references unknown node: " + edge.getTarget());
            }
        }
    }

    /**
     * A step may only use the output of another step of the same process. Whether that step comes earlier and says what
     * it makes is not checked here: those are unfinished recipes, not broken ones. Moving a step would otherwise stop
     * every later save. The editor lists them among the things to fix before cooking.
     */
    private void validateStepOutputReferences(Process process, List<String> errors) {
        List<ProcessNode> nodes = process.getNodes() == null ? List.of() : process.getNodes();
        Map<String, ProcessNode> nodeById = new LinkedHashMap<>();
        for (ProcessNode node : nodes) {
            if (node == null || isBlank(node.getId())) continue;
            nodeById.putIfAbsent(node.getId(), node);
        }

        for (ProcessNode consumer : nodeById.values()) {
            if (consumer.getKind() != ProcessNodeKind.STEP) continue;
            for (String sourceId : stepOutputReferences(consumer)) {
                String label = "node " + consumer.getId() + " step-output reference " + sourceId;
                ProcessNode source = nodeById.get(sourceId);
                if (sourceId.equals(consumer.getId())) {
                    errors.add(label + ": a step cannot use its own output");
                } else if (source == null) {
                    errors.add(label + ": references an unknown node");
                } else if (source.getKind() != ProcessNodeKind.STEP) {
                    errors.add(label + ": only a STEP's output can be referenced, not a " + source.getKind());
                }
            }
        }
    }

    /** {@code data.step.actionOn.steps[].stepId} — the shape recipe-tool/model/recipeStepData.ts writes. */
    private List<String> stepOutputReferences(ProcessNode node) {
        List<String> ids = new ArrayList<>();
        if (!(stepData(node).get("actionOn") instanceof Map<?, ?> actionOn)) return ids;
        if (!(actionOn.get("steps") instanceof List<?> references)) return ids;
        for (Object reference : references) {
            Object stepId = reference instanceof Map<?, ?> entry ? entry.get("stepId") : null;
            ids.add(stepId == null ? "" : String.valueOf(stepId));
        }
        return ids;
    }

    private Map<?, ?> stepData(ProcessNode node) {
        return node.getData() != null && node.getData().get("step") instanceof Map<?, ?> step ? step : Map.of();
    }

    private void validateSingleMainProcess(Process process, Collection<Process> recipeProcesses, List<String> errors) {
        if (process.getType() != ProcessType.MAIN) {
            return;
        }

        boolean anotherMainExists = recipeProcesses.stream()
                .filter(existing -> existing.getType() == ProcessType.MAIN)
                .anyMatch(existing -> process.getId() == null || !process.getId().equals(existing.getId()));

        if (anotherMainExists) {
            errors.add("recipe " + process.getRecipeId() + " already has a MAIN process");
        }
    }

    private boolean isEmptyData(Map<String, Object> data) {
        return data == null || data.isEmpty();
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
