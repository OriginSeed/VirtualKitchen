package com.processVisualisation.virtualKitchen.ai.recipe.workflow.controller;

import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowEstimateDTO;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * What a complete new recipe (steps, pictures and voice) would cost the caller, for the Create page, where no recipe
 * exists yet to ask {@link RecipeAiWorkflowController#estimate} about.
 */
@RestController
@RequestMapping("/api/v1/ai/new-recipe-estimate")
public class NewRecipeEstimateController {

    private final RecipeAiWorkflowService workflowService;

    public NewRecipeEstimateController(RecipeAiWorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @GetMapping
    public ApiResponse<RecipeAiWorkflowEstimateDTO> estimate() {
        return ApiResponse.<RecipeAiWorkflowEstimateDTO>builder()
                .success(true)
                .message("AI usage estimate")
                .data(workflowService.estimateNewRecipe(CurrentUser.requireUserId()))
                .timestamp(LocalDateTime.now())
                .build();
    }
}
