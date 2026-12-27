package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import com.processVisualisation.virtualKitchen.ai.recipe.narration.NarrationScriptBuilder;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationInput;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.RecipeProcessVisualizationService;
import com.processVisualisation.virtualKitchen.recipe.model.PreparationFlows;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Collects a recipe's English texts for Cook mode from its saved processes, in cooking order. The app never sends a
 * text to translate: anybody could otherwise store any words in a recipe others can open.
 * <p>
 * Amounts, units, heat levels and times are not collected: the app shows those from the recipe itself.
 */
@Component
public class CookTextCollector {

    private static final String YES_HANDLE = "condition-yes";
    /** The main process's usual name, which the app never shows. */
    private static final Pattern GENERIC_NAME = Pattern.compile("(?i)main(\\s+process)?");

    private final RecipeProcessVisualizationService stepSource;
    private final NarrationScriptBuilder scriptBuilder;

    public CookTextCollector(RecipeProcessVisualizationService stepSource, NarrationScriptBuilder scriptBuilder) {
        this.stepSource = stepSource;
        this.scriptBuilder = scriptBuilder;
    }

    public List<CookText> collect(List<Process> processes) {
        List<CookText> texts = new ArrayList<>();
        Map<String, CookText> names = new LinkedHashMap<>();
        for (RecipeProcessVisualizationService.ProcessStepPreparation prepared : stepSource.prepareStepContexts(processes)) {
            Process process = prepared.process();
            String processName = clean(process.getName());
            if (!GENERIC_NAME.matcher(processName).matches()) {
                add(texts, CookText.PROCESS_PREFIX + process.getId(), fields(CookText.NAME, processName));
            }
            for (RecipeProcessVisualizationService.StepContext step : prepared.steps()) {
                Map<String, Object> saved = section(step.node().getData(), "step");
                add(texts, idOf(process, step.node()), stepFields(step.input(), saved));
                collectNames(step.input(), saved, names);
            }
            for (Process.ProcessNode node : process.getNodes() == null ? List.<Process.ProcessNode>of() : process.getNodes()) {
                if (node.getKind() == ProcessNodeKind.CONDITION) {
                    add(texts, idOf(process, node), checkFields(process, node));
                }
            }
        }
        texts.addAll(names.values());
        return texts;
    }

    private Map<String, String> stepFields(RecipeProcessVisualizationInput input, Map<String, Object> saved) {
        String title = clean(saved.get("title"));
        String details = clean(input.actionDescription());
        String result = clean(input.expectedOutput());
        boolean hasOwnSpokenText = !clean(input.summary()).isEmpty();
        return fields(
                CookText.TITLE, title.isEmpty() ? plainTitle(input) : title,
                CookText.SPOKEN, scriptBuilder.build(input).text(),
                // Without a spoken text of its own, the step's spoken text already holds its description.
                CookText.DETAILS, hasOwnSpokenText ? details : "",
                CookText.RESULT, result);
    }

    /** "Fry onion, garlic" for a step without a title. */
    private static String plainTitle(RecipeProcessVisualizationInput input) {
        List<String> targets = new ArrayList<>();
        input.ingredients().forEach(ingredient -> targets.add(clean(ingredient.name()).toLowerCase(Locale.ROOT)));
        targets.addAll(input.subprocessNames());
        return (clean(input.action()) + " " + String.join(", ", targets)).trim();
    }

    private static Map<String, String> checkFields(Process process, Process.ProcessNode node) {
        Map<String, Object> data = node.getData() == null ? Map.of() : node.getData();
        Map<String, Object> condition = section(data, "condition");
        return fields(
                CookText.QUESTION, firstOf(condition.get("question"), data.get("title")),
                CookText.YES, answer(process, node, YES_HANDLE, condition.get("successLabel"), data.get("yesLabel"), "Yes"),
                CookText.NO, answer(process, node, PreparationFlows.CONDITION_NO_HANDLE,
                        condition.get("failureLabel"), data.get("noLabel"), "No"),
                CookText.NOTES, firstOf(condition.get("notes"), data.get("description")));
    }

    /** An answer as Cook mode shows it: the label on its connection, else the check's own. */
    private static String answer(Process process, Process.ProcessNode node, String handle, Object... labels) {
        if (process.getEdges() != null) {
            for (Process.ProcessEdge edge : process.getEdges()) {
                if (node.getId().equals(edge.getSource()) && handle.equals(edge.getSourceHandle()) && !clean(edge.getLabel()).isEmpty()) {
                    return clean(edge.getLabel());
                }
            }
        }
        return firstOf(labels);
    }

    /** The ingredients, and the units, cuts, heat levels and notes the cook wrote in their own words. */
    private static void collectNames(RecipeProcessVisualizationInput input, Map<String, Object> saved, Map<String, CookText> names) {
        input.ingredients().forEach(ingredient -> addName(names, ingredient.name()));
        if ("custom".equals(saved.get("flameLevelId"))) {
            addName(names, saved.get("customFlameLevel"));
        }
        Object ingredients = section(saved, "actionOn").get("ingredients");
        if (!(ingredients instanceof List<?> entries)) {
            return;
        }
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> ingredient)) {
                continue;
            }
            addName(names, ingredient.get("notes"));
            if ("custom".equals(ingredient.get("unit"))) {
                addName(names, ingredient.get("customUnit"));
            }
            if ("custom".equals(ingredient.get("preparationStyleId"))) {
                addName(names, ingredient.get("customPreparationStyle"));
            }
        }
    }

    private static void addName(Map<String, CookText> names, Object value) {
        String name = clean(value);
        if (!name.isEmpty()) {
            String id = CookText.NAME_PREFIX + name.toLowerCase(Locale.ROOT);
            names.putIfAbsent(id, new CookText(id, Map.of(CookText.NAME, name)));
        }
    }

    private static void add(List<CookText> texts, String id, Map<String, String> fields) {
        if (!fields.isEmpty()) {
            texts.add(new CookText(id, fields));
        }
    }

    private static String idOf(Process process, Process.ProcessNode node) {
        return process.getId() + ":" + node.getId();
    }

    /** Field names and texts in turn; blank texts are left out. */
    private static Map<String, String> fields(String... namesAndTexts) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 0; i < namesAndTexts.length; i += 2) {
            if (!namesAndTexts[i + 1].isBlank()) {
                fields.put(namesAndTexts[i], namesAndTexts[i + 1]);
            }
        }
        return fields;
    }

    private static String firstOf(Object... values) {
        for (Object value : values) {
            if (!clean(value).isEmpty()) {
                return clean(value);
            }
        }
        return "";
    }

    /** The named map inside {@code data}, or {@code data} itself for older recipes that kept the fields there. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> section(Map<String, Object> data, String key) {
        if (data == null) {
            return Map.of();
        }
        return data.get(key) instanceof Map<?, ?> nested ? (Map<String, Object>) nested : data;
    }

    private static String clean(Object value) {
        return value == null ? "" : value.toString().replaceAll("\\s+", " ").trim();
    }
}
