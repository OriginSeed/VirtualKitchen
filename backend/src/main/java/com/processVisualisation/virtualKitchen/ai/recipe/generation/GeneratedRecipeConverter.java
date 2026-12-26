package com.processVisualisation.virtualKitchen.ai.recipe.generation;

import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.GeneratedActionOnDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.GeneratedActionOnIngredientDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.GeneratedRecipeProcessDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.GeneratedRecipeStepDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationResultDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessEdgeDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessMeasuredDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessNodeDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessPositionDTO;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.StepAnnotations;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns an AI-generated recipe into the steps and connections a recipe is saved with, for recipes no open page is
 * there to load (starter recipes). A recipe gets its MAIN process and one Preparation holding every generated
 * preparation as its own flow; a preparation's {@code ref} stands for that flow's last step, which carries the
 * preparation's name as its Expected Output.
 * <p>
 * The frontend twin is features/recipe-tool/editor/adapters/recipeProcessGenerationConverter.ts; both are tested
 * against src/test/resources/generation/generated-recipe-cases.json. Only the drawing differs: this one puts the
 * nodes on a plain grid, and the editor's Auto Arrange lays them out for the screen.
 */
@Component
public class GeneratedRecipeConverter {

    static final String DEFAULT_MAIN_NAME = "Main Process";

    private static final String STEP_TYPE = "processStepNode";
    private static final String CONDITION_TYPE = "conditionNode";
    private static final String YES_HANDLE = "condition-yes";
    private static final String NO_HANDLE = "condition-no";

    private static final double STEP_WIDTH = 280;
    private static final double STEP_HEIGHT = 160;
    private static final double CONDITION_SIZE = 190;

    private static final int NODES_PER_ROW = 3;
    private static final double ORIGIN_X = 120;
    private static final double ORIGIN_Y = 80;
    private static final double COLUMN_WIDTH = STEP_WIDTH + 96;
    /** Room for a step card with its texts, which grows past the stored height. */
    private static final double ROW_HEIGHT = 420;

    private static final Pattern DURATION = Pattern.compile("^(\\d+(?:\\.\\d+)?)\\s*([a-zA-Z]+)");

    private final RecipeStepVocabularyProvider vocabulary;

    public GeneratedRecipeConverter(RecipeStepVocabularyProvider vocabulary) {
        this.vocabulary = vocabulary;
    }

    /** One process's steps and connections. */
    public record Flow(List<ProcessNodeDTO> nodes, List<ProcessEdgeDTO> edges) {
    }

    /**
     * @param mainName    the MAIN process's name
     * @param preparation the Preparation, or null when the recipe has none
     * @param problems    references that lead nowhere; when there are any, the result must not be saved
     */
    public record Converted(String mainName, Flow main, Flow preparation, List<String> problems) {
    }

    /** What a preparation's {@code ref} stands for: the last step of its flow. */
    private record Prepared(long processId, String stepId) {
    }

    /** One preparation's steps, before they become nodes. */
    private record PreparationFlow(String name, List<GeneratedRecipeStepDTO> steps, List<String> nodeIds) {
    }

    public static boolean hasPreparations(RecipeProcessGenerationResultDTO result) {
        return result.getSubprocesses() != null && !result.getSubprocesses().isEmpty();
    }

    /**
     * @param preparationId the id of the process the preparations are saved in, which the steps using them refer to;
     *                      any value when the result has none
     */
    public Converted convert(RecipeProcessGenerationResultDTO result, long preparationId) {
        List<String> problems = new ArrayList<>();
        Map<String, Prepared> preparedByRef = new HashMap<>();
        List<PreparationFlow> flows = new ArrayList<>();
        for (GeneratedRecipeProcessDTO preparation : orEmpty(result.getSubprocesses())) {
            List<GeneratedRecipeStepDTO> steps = orEmpty(preparation.getSteps());
            List<String> nodeIds = newIds(steps.size());
            int output = lastStepIndex(steps);
            if (!text(preparation.getRef()).isEmpty() && output >= 0) {
                preparedByRef.put(preparation.getRef(), new Prepared(preparationId, nodeIds.get(output)));
            }
            flows.add(new PreparationFlow(text(preparation.getName()), steps, nodeIds));
        }

        List<ProcessNodeDTO> preparationNodes = new ArrayList<>();
        List<ProcessEdgeDTO> preparationEdges = new ArrayList<>();
        int row = 0;
        for (PreparationFlow flow : flows) {
            // Flows are independent: a preparation never uses another one.
            Flow built = buildFlow(flow.steps(), flow.nodeIds(), Map.of(),
                    "Preparation \"" + (flow.name().isEmpty() ? "Preparation" : flow.name()) + "\"", flow.name().strip(), row, problems);
            preparationNodes.addAll(built.nodes());
            preparationEdges.addAll(built.edges());
            row += rowsOf(built.nodes().size());
        }

        GeneratedRecipeProcessDTO main = result.getMainProcess();
        List<GeneratedRecipeStepDTO> mainSteps = orEmpty(main.getSteps());
        Flow mainFlow = buildFlow(mainSteps, newIds(mainSteps.size()), preparedByRef, "Main process", "", 0, problems);
        return new Converted(text(main.getName()).isEmpty() ? DEFAULT_MAIN_NAME : main.getName(), mainFlow,
                flows.isEmpty() ? null : new Flow(preparationNodes, preparationEdges), problems);
    }

    /**
     * The steps are in cooking order, so each leads to the next. A check goes on with "Yes", and with "No" back to the
     * step it checks (the nearest one before it), which is repeated until the check passes.
     *
     * @param outputName the name the flow's last step gets as its Expected Output; empty for the MAIN process
     */
    private Flow buildFlow(List<GeneratedRecipeStepDTO> steps, List<String> nodeIds, Map<String, Prepared> preparedByRef,
                           String label, String outputName, int firstRow, List<String> problems) {
        Map<String, String> nodeIdByStepId = new HashMap<>();
        for (int i = 0; i < steps.size(); i++) {
            if (!text(steps.get(i).getStepId()).isEmpty()) nodeIdByStepId.put(steps.get(i).getStepId(), nodeIds.get(i));
        }

        int last = lastStepIndex(steps);
        List<ProcessNodeDTO> nodes = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            GeneratedRecipeStepDTO step = steps.get(i);
            ProcessPositionDTO position = new ProcessPositionDTO(ORIGIN_X + (i % NODES_PER_ROW) * COLUMN_WIDTH,
                    ORIGIN_Y + (firstRow + i / NODES_PER_ROW) * ROW_HEIGHT);
            if (isCondition(step)) {
                nodes.add(conditionNode(step, nodeIds.get(i), position));
                continue;
            }
            String expectedOutput = i == last && !outputName.isEmpty() ? outputName : text(step.getExpectedOutput());
            nodes.add(stepNode(step, nodeIds.get(i), position, expectedOutput, preparedByRef, nodeIdByStepId,
                    label + ", step " + (i + 1), problems));
        }

        List<ProcessEdgeDTO> edges = new ArrayList<>();
        String checkedStep = null;
        for (int i = 0; i < nodes.size(); i++) {
            String id = nodeIds.get(i);
            String next = i + 1 < nodes.size() ? nodeIds.get(i + 1) : null;
            if (!isCondition(steps.get(i))) {
                if (next != null) edges.add(edge(id, next, null, null));
                checkedStep = id;
                continue;
            }
            if (next != null) edges.add(edge(id, next, YES_HANDLE, "Yes"));
            String repeat = checkedStep != null ? checkedStep : next;
            if (repeat != null) edges.add(edge(id, repeat, NO_HANDLE, "No"));
        }
        return new Flow(nodes, edges);
    }

    private ProcessNodeDTO stepNode(GeneratedRecipeStepDTO generated, String nodeId, ProcessPositionDTO position,
                                    String expectedOutput, Map<String, Prepared> preparedByRef,
                                    Map<String, String> nodeIdByStepId, String label, List<String> problems) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("action", vocabulary.resolveActionId(generated.getAction()).orElse(""));
        step.put("customActionName", text(generated.getCustomActionName()));
        step.put("actionOn", actionOn(generated.getActionOn(), preparedByRef, nodeIdByStepId, label, problems));
        step.put("actionDescription", resolveAnnotations(text(generated.getActionDescription()), preparedByRef, nodeIdByStepId));
        step.put("expectedOutput", expectedOutput);
        step.put("title", text(generated.getTitle()));
        step.put("summary", text(generated.getSummary()));
        step.put("flameLevelId", vocabulary.isFlameLevelId(generated.getFlameLevel()) ? generated.getFlameLevel() : "");
        step.put("customFlameLevel", "");
        boolean hasTemperature = generated.getTemperatureValue() != null;
        step.put("temperatureValue", hasTemperature
                ? BigDecimal.valueOf(generated.getTemperatureValue()).stripTrailingZeros().toPlainString() : "");
        step.put("temperatureUnit", hasTemperature && vocabulary.temperatureUnitIds().contains(generated.getTemperatureUnit())
                ? generated.getTemperatureUnit() : "");
        putDuration(step, "duration", generated.getDuration());
        putDuration(step, "repeatInterval", generated.getRepeatInterval());

        Map<String, Object> data = new LinkedHashMap<>();
        // Without a title the app derives one from what the step works on, whenever it reads the step.
        String title = text(generated.getTitle()).strip();
        data.put("title", title.isEmpty() ? vocabulary.actionLabel(text(generated.getAction())) : title);
        data.put("step", step);
        data.put("sectionId", null);
        return node(nodeId, ProcessNodeKind.STEP, STEP_TYPE, data, position, STEP_WIDTH, STEP_HEIGHT);
    }

    private static ProcessNodeDTO conditionNode(GeneratedRecipeStepDTO generated, String nodeId, ProcessPositionDTO position) {
        String question = text(generated.getTitle());
        // A check's text is read, not linked: annotations become plain words.
        List<String> parts = new ArrayList<>();
        String description = StepAnnotations.toPlainText(generated.getActionDescription());
        if (!description.isEmpty()) parts.add(description);
        if (!text(generated.getExpectedOutput()).isEmpty()) parts.add("Expected: " + generated.getExpectedOutput());
        String notes = String.join(" ", parts);

        Map<String, Object> condition = new LinkedHashMap<>();
        condition.put("question", question);
        condition.put("expectedResult", "failure".equals(generated.getExpectedResult()) ? "failure" : "success");
        condition.put("successLabel", "Yes");
        condition.put("failureLabel", "No");
        condition.put("notes", notes);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("title", question.isBlank() ? "Condition?" : question.strip());
        data.put("condition", condition);
        data.put("description", notes);
        data.put("yesLabel", "Yes");
        data.put("noLabel", "No");
        data.put("sectionId", null);
        return node(nodeId, ProcessNodeKind.CONDITION, CONDITION_TYPE, data, position, CONDITION_SIZE, CONDITION_SIZE);
    }

    private Map<String, Object> actionOn(GeneratedActionOnDTO generated, Map<String, Prepared> preparedByRef,
                                         Map<String, String> nodeIdByStepId, String label, List<String> problems) {
        List<Object> ingredients = new ArrayList<>();
        List<Object> processes = new ArrayList<>();
        LinkedHashSet<String> stepIds = new LinkedHashSet<>();
        if (generated != null) {
            for (GeneratedActionOnIngredientDTO ingredient : orEmpty(generated.getIngredients())) {
                Map<String, Object> entry = ingredient(ingredient);
                if (entry != null) ingredients.add(entry);
            }
            for (String ref : orEmpty(generated.getProcesses())) {
                Prepared prepared = preparedByRef.get(ref);
                if (prepared == null) {
                    problems.add(label + " uses an unknown preparation \"" + ref + "\"");
                    continue;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("processId", prepared.processId());
                entry.put("stepId", prepared.stepId());
                processes.add(entry);
            }
            for (String ref : orEmpty(generated.getSteps())) {
                String nodeId = nodeIdByStepId.get(ref);
                if (nodeId == null) problems.add(label + " uses the output of an unknown step \"" + ref + "\"");
                else stepIds.add(nodeId);
            }
        }
        Map<String, Object> actionOn = new LinkedHashMap<>();
        actionOn.put("ingredients", ingredients);
        actionOn.put("processes", processes);
        actionOn.put("steps", new ArrayList<Object>(stepIds.stream().map(id -> Map.of("stepId", id)).toList()));
        return actionOn;
    }

    /** Null only for an entry that names no ingredient at all. */
    private Map<String, Object> ingredient(GeneratedActionOnIngredientDTO generated) {
        String customName = text(generated.getCustomIngredientName());
        String id = text(generated.getIngredientId()).strip();
        if (id.isEmpty()) {
            if (customName.isEmpty()) return null;
            id = RecipeStepVocabularyProvider.CUSTOM_ID;
        }
        String unit = vocabulary.resolveUnitId(generated.getUnit()).orElse("");
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("ingredientId", id);
        if (RecipeStepVocabularyProvider.CUSTOM_ID.equals(id)) entry.put("customIngredientName", customName);
        entry.put("quantity", wholeWhenWhole(generated.getQuantity()));
        entry.put("unit", unit);
        if (RecipeStepVocabularyProvider.CUSTOM_ID.equals(unit)) entry.put("customUnit", text(generated.getCustomUnit()));
        if (!text(generated.getNotes()).isBlank()) entry.put("notes", generated.getNotes());
        entry.put("preparationStyleId", vocabulary.resolvePreparationStyleId(generated.getPreparationStyle()).orElse(""));
        entry.put("customPreparationStyle", text(generated.getCustomPreparationStyle()));
        return entry;
    }

    /** An annotation whose target is unknown becomes its plain words. */
    private static String resolveAnnotations(String description, Map<String, Prepared> preparedByRef, Map<String, String> nodeIdByStepId) {
        return StepAnnotations.remapIds(description, annotation -> switch (annotation.kind()) {
            case StepAnnotations.PREPARED -> {
                Prepared prepared = preparedByRef.get(annotation.id());
                yield prepared == null ? null : StepAnnotations.preparedId(prepared.processId(), prepared.stepId());
            }
            case StepAnnotations.STEP -> nodeIdByStepId.get(annotation.id());
            default -> annotation.id();
        });
    }

    /** "5 minutes" as a value and a unit; both empty when the text is not a number and a known unit. */
    private void putDuration(Map<String, Object> step, String field, String duration) {
        Matcher matcher = DURATION.matcher(text(duration).strip());
        String unit = matcher.find() ? vocabulary.resolveDurationUnit(matcher.group(2)).orElse("") : "";
        step.put(field + "Value", unit.isEmpty() ? "" : matcher.group(1));
        step.put(field + "Unit", unit);
    }

    private static ProcessNodeDTO node(String id, ProcessNodeKind kind, String type, Map<String, Object> data,
                                       ProcessPositionDTO position, double width, double height) {
        return ProcessNodeDTO.builder()
                .id(id).kind(kind).type(type).data(data).position(position)
                .width(width).height(height).measured(new ProcessMeasuredDTO(width, height))
                .draggable(true).selectable(true).deletable(true)
                .build();
    }

    private static ProcessEdgeDTO edge(String source, String target, String sourceHandle, String label) {
        return ProcessEdgeDTO.builder()
                .id(UUID.randomUUID().toString()).source(source).target(target).sourceHandle(sourceHandle).label(label)
                .build();
    }

    /** 2 instead of 2.0, as the amount is stored when the app saves it. */
    private static Number wholeWhenWhole(Double quantity) {
        if (quantity == null) return null;
        return quantity == Math.rint(quantity) && Math.abs(quantity) < Integer.MAX_VALUE ? (Number) quantity.intValue() : quantity;
    }

    private static boolean isCondition(GeneratedRecipeStepDTO step) {
        return "CONDITION".equals(step.getNodeType());
    }

    private static int lastStepIndex(List<GeneratedRecipeStepDTO> steps) {
        for (int i = steps.size() - 1; i >= 0; i--) {
            if (!isCondition(steps.get(i))) return i;
        }
        return -1;
    }

    private static int rowsOf(int nodes) {
        return (nodes + NODES_PER_ROW - 1) / NODES_PER_ROW;
    }

    private static List<String> newIds(int count) {
        List<String> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) ids.add(UUID.randomUUID().toString());
        return ids;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
