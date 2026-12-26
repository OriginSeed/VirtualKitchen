package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowEstimateDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType;
import org.springframework.stereotype.Component;

/** What a run costs its admin, at the prices of this moment. */
@Component
public class StarterRecipeCredits {

    /**
     * @param perRecipe the most one recipe can cost: its text, steps, pictures and voice
     * @param perSearch what finding the dishes costs
     * @param available what the admin has
     */
    public record Prices(int perRecipe, int perSearch, int available) {

        /** How many recipes the available credits are enough for. */
        public int affordableRecipes() {
            return perRecipe <= 0 ? Integer.MAX_VALUE : available / perRecipe;
        }
    }

    private final RecipeAiWorkflowService workflows;
    private final CreditService credits;

    public StarterRecipeCredits(RecipeAiWorkflowService workflows, CreditService credits) {
        this.workflows = workflows;
        this.credits = credits;
    }

    public Prices prices(Long userId) {
        RecipeAiWorkflowEstimateDTO recipe = workflows.estimateNewRecipe(userId);
        // The steps are one text request, as the recipe text and the dish list are.
        int text = recipe.getTasks().stream().filter(task -> task.getTask() == RecipeAiTaskType.PROCESS)
                .mapToInt(RecipeAiWorkflowEstimateDTO.TaskEstimate::getMaxCredits).findFirst().orElse(0);
        return new Prices(recipe.getMaxCredits() + text, text, credits.getOrCreateAccount(userId).getAvailableBalance());
    }
}
