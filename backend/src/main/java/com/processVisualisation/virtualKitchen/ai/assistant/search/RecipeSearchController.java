package com.processVisualisation.virtualKitchen.ai.assistant.search;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import com.processVisualisation.virtualKitchen.common.web.InputLimits;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/** AI search over the user's own and the public recipes ({@link RecipeSearchService}). Each search is one AI call. */
@RestController
@RequestMapping("/api/v1/assistant/recipe-search")
public class RecipeSearchController {

    /**
     * @param requestId the client's id for this search, so a repeated request is not run (or charged) twice
     */
    public record SearchRequest(
            @NotBlank(message = "Tell us what you want to cook")
            @Size(max = InputLimits.CHAT_PROMPT, message = "A search can be at most " + InputLimits.CHAT_PROMPT + " characters")
            String question,
            @Size(max = InputLimits.ID) String requestId) {
    }

    private final RecipeSearchService service;

    public RecipeSearchController(RecipeSearchService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<RecipeSearchService.Result> search(@Valid @RequestBody SearchRequest request) {
        RecipeSearchService.Result result = service.search(CurrentUser.requireUserId(), request.question(), request.requestId());
        return ApiResponse.<RecipeSearchService.Result>builder()
                .success(true).message("Recipes found").data(result).timestamp(LocalDateTime.now()).build();
    }
}
