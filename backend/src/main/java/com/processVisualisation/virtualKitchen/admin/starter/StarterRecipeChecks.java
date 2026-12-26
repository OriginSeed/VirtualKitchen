package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.RecipeProcessGenerationJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationResultDTO;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.validation.RecipeReadinessEvaluator;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * What must be true before a starter recipe is approved or goes public, since nobody reads it first. This finds
 * incomplete recipes, not wrong ones. That every step has its picture and voice is not checked here: the workflow is
 * only complete when all of them were made.
 */
@Component
public class StarterRecipeChecks {

    private final ProcessRepository processes;
    private final RecipeReadinessEvaluator readiness;
    private final RecipeProcessGenerationJobService generationJobs;
    private final PublicRecipeNames publicNames;

    public StarterRecipeChecks(ProcessRepository processes, RecipeReadinessEvaluator readiness,
                               RecipeProcessGenerationJobService generationJobs, PublicRecipeNames publicNames) {
        this.processes = processes;
        this.readiness = readiness;
        this.generationJobs = generationJobs;
        this.publicNames = publicNames;
    }

    /** Why pictures and voice can't be made for the saved steps yet, or null. */
    public String stepsProblem(Long recipeId) {
        return stepsProblem(processes.findByRecipeId(recipeId));
    }

    private String stepsProblem(List<Process> saved) {
        RecipeReadinessEvaluator.Readiness result = readiness.evaluate(saved);
        return result.ready() ? null : RecipeReadinessEvaluator.summarize(result);
    }

    /** Why the finished recipe should not go public by itself, or null. */
    public String publishProblem(Long ownerId, Dish dish, String generationJobId) {
        List<Process> saved = processes.findByRecipeId(dish.getRecipeId());
        String steps = stepsProblem(saved);
        if (steps != null) return steps;
        if (saved.stream().noneMatch(StarterRecipeChecks::usesAnIngredient)) return "The recipe has no ingredients.";

        RecipeProcessGenerationResultDTO result = generationJobId == null ? null
                : generationJobs.getJobStatus(ownerId, dish.getRecipeId(), generationJobId).getResult();
        if (result != null && result.getWarnings() != null && !result.getWarnings().isEmpty()) return result.getWarnings().get(0);

        return publicNames.isTaken(dish.getName(), dish.getRecipeId()) ? "There is already a public recipe with this name." : null;
    }

    private static boolean usesAnIngredient(Process process) {
        return process.getNodes() != null && process.getNodes().stream().anyMatch(node ->
                node.getData() != null && node.getData().get("step") instanceof Map<?, ?> step
                        && step.get("actionOn") instanceof Map<?, ?> actionOn
                        && actionOn.get("ingredients") instanceof Collection<?> ingredients && !ingredients.isEmpty());
    }
}
