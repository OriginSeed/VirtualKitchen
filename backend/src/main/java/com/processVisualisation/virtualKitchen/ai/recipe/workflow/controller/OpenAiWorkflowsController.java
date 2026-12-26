package com.processVisualisation.virtualKitchen.ai.recipe.workflow.controller;

import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowService;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The recipes AI is still making for the caller, so any page can show them again after a reload
 * ({@link RecipeJobsController} then has the details of each).
 */
@RestController
@RequestMapping("/api/v1/ai/open-workflows")
public class OpenAiWorkflowsController {

    private final RecipeAiWorkflowService workflowService;

    public OpenAiWorkflowsController(RecipeAiWorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    /** Recipe ids, the newest run first. */
    @GetMapping
    public ApiResponse<List<Long>> openRecipeIds() {
        return ApiResponse.<List<Long>>builder()
                .success(true)
                .message("Recipes AI is working on")
                .data(workflowService.findOpenRecipeIds(CurrentUser.requireUserId()))
                .timestamp(LocalDateTime.now())
                .build();
    }
}
