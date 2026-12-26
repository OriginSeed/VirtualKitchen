package com.processVisualisation.virtualKitchen.ai.assistant.context;

import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.RecipeStoryboardJobService;
import com.processVisualisation.virtualKitchen.recipe.model.DerivedNutrition;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.nutrition.EffectiveNutrition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Describes one recipe version for a recipe-assistant prompt: its name, servings, nutrition (and how complete the
 * calculation is), and every step with its ingredients, written by the storyboard serializer (the same readable
 * JSON the storyboard and AI refinement read).
 */
@Service
public class RecipeChatContextService {

    private static final Logger log = LoggerFactory.getLogger(RecipeChatContextService.class);

    /** Upper bound on the steps JSON, so a huge recipe can't blow the prompt up. */
    static final int MAX_STEPS_CHARS = 24_000;

    private final RecipeStoryboardJobService recipeSource;

    public RecipeChatContextService(RecipeStoryboardJobService recipeSource) {
        this.recipeSource = recipeSource;
    }

    public String describe(RecipeTemplate recipe) {
        StringBuilder out = new StringBuilder();
        out.append("Name: ").append(recipe.getName()).append('\n');
        if (StringUtils.hasText(recipe.getVersionLabel())) {
            out.append("Version: ").append(recipe.getVersionLabel()).append('\n');
        }
        if (StringUtils.hasText(recipe.getDescription())) {
            out.append("Description: ").append(clip(recipe.getDescription().trim(), 600)).append('\n');
        }
        Integer servings = recipe.getNutrition() == null ? null : recipe.getNutrition().getServings();
        out.append("Servings: ").append(servings == null ? "not set" : servings).append('\n');
        out.append(nutritionLines(recipe));
        out.append("Steps (JSON; ingredient lines are \"quantity unit name (preparation)\"):\n");
        out.append(stepsJson(recipe));
        return out.toString().trim();
    }

    private static String nutritionLines(RecipeTemplate recipe) {
        String values = NutritionText.of(EffectiveNutrition.of(recipe));
        DerivedNutrition derived = recipe.getDerivedNutrition();
        boolean perServing = derived != null && derived.getPerServing() != null;
        StringBuilder out = new StringBuilder("Nutrition")
                .append(perServing ? " per serving" : EffectiveNutrition.isWholeRecipe(recipe) ? " (whole recipe)" : "")
                .append(": ").append(values == null ? "unknown" : values).append('\n');
        if (derived != null && derived.getTotalLines() > 0) {
            out.append("Nutrition is estimated from ").append(derived.getCountedLines()).append(" of ")
                    .append(derived.getTotalLines()).append(" ingredient lines (")
                    .append(Math.round(derived.getCoverage() * 100)).append("% coverage)");
            if (!derived.isComplete()) out.append("; some ingredient values are still being estimated");
            out.append('\n');
            List<String> skipped = derived.getSkipped() == null ? List.of() : derived.getSkipped().stream()
                    .map(DerivedNutrition.Skipped::getName).filter(StringUtils::hasText).limit(10).toList();
            if (!skipped.isEmpty()) out.append("Not counted: ").append(String.join(", ", skipped)).append('\n');
            List<String> rough = derived.getLowConfidence() == null ? List.of() : derived.getLowConfidence().stream().limit(10).toList();
            if (!rough.isEmpty()) out.append("Rough values for: ").append(String.join(", ", rough)).append('\n');
        }
        return out.toString();
    }

    private String stepsJson(RecipeTemplate recipe) {
        try {
            String json = recipeSource.loadSource(recipe.getId()).json();
            if (json.length() > MAX_STEPS_CHARS) {
                return json.substring(0, MAX_STEPS_CHARS) + "\n(recipe truncated: it is too long to show in full)";
            }
            return json;
        } catch (RuntimeException e) {
            log.warn("event=assistant_recipe_context_failed recipeId={} errorType={}", recipe.getId(),
                    e.getClass().getSimpleName());
            return "(the steps could not be loaded)";
        }
    }

    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
