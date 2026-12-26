package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantScope;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.ai.platform.preference.RunModelChoices;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * The recipe assistant chat: the user's general thread ({@code scope=GLOBAL}), one thread per recipe version
 * ({@code scope=RECIPE&recipeId=..}) and the recipe creator thread ({@code scope=CREATE}). Sending a message runs one AI call and returns the reply.
 */
@RestController
@RequestMapping("/api/v1/assistant/threads")
public class AssistantController {

    private final AssistantService service;
    private final RunModelChoices runModelChoices;

    public AssistantController(AssistantService service, RunModelChoices runModelChoices) {
        this.service = service;
        this.runModelChoices = runModelChoices;
    }

    @GetMapping
    public ApiResponse<ThreadView> get(@RequestParam AssistantScope scope, @RequestParam(required = false) Long recipeId,
                                       @RequestParam(required = false) String conversationId) {
        AssistantThread thread = service.thread(CurrentUser.requireUserId(), scope, recipeId, conversationId);
        return ok("Assistant thread", new ThreadView(thread.getScope(), thread.getRecipeId(), thread.getMessages(),
                thread.getUpdatedAt()));
    }

    @DeleteMapping
    public ApiResponse<Void> clear(@RequestParam AssistantScope scope, @RequestParam(required = false) Long recipeId,
                                   @RequestParam(required = false) String conversationId) {
        service.clear(CurrentUser.requireUserId(), scope, recipeId, conversationId);
        return ok("Assistant thread cleared", null);
    }

    @PostMapping("/messages")
    public ApiResponse<AssistantService.Exchange> send(@Valid @RequestBody SendRequest request) {
        Long userId = CurrentUser.requireUserId();
        AssistantService.Exchange exchange = runModelChoices.startWith(request.modelKeys(), () -> service.send(
                userId, request.scope(), request.recipeId(), request.conversationId(), request.text(), request.focus(),
                request.preferences(), request.clientMessageId()));
        return ok("Assistant reply", exchange);
    }

    @PutMapping("/messages/{messageId}/applied")
    public ApiResponse<AssistantThread.Message> applied(@PathVariable String messageId,
                                                        @Valid @RequestBody AppliedRequest request) {
        AssistantThread.Message message = service.markApplied(CurrentUser.requireUserId(), request.recipeId(),
                messageId, request.suggestionIds(), request.versionId());
        return ok("Suggestions marked applied", message);
    }

    /**
     * @param conversationId the new recipe this conversation is about (scope CREATE only)
     * @param focus       one-off focus chips such as "Low sodium"
     * @param preferences the recipe creator's options (scope CREATE only)
     * @param modelKeys   optional per-message quality, e.g. {@code {"TEXT_TO_TEXT": "HIGH"}}; empty = account setting
     */
    public record SendRequest(
            @NotNull AssistantScope scope,
            Long recipeId,
            @Size(max = InputLimits.ID) String conversationId,
            @NotBlank(message = "Type a message first")
            @Size(max = InputLimits.CHAT_PROMPT, message = "Messages can be at most " + InputLimits.CHAT_PROMPT + " characters")
            String text,
            @Size(max = 10) List<String> focus,
            @Valid CreatorPreferences preferences,
            @Size(max = InputLimits.ID) String clientMessageId,
            Map<String, String> modelKeys) {
    }

    public record AppliedRequest(@NotNull Long recipeId, @NotNull @Size(min = 1, max = 20) List<String> suggestionIds,
                                 Long versionId) {
    }

    public record ThreadView(AssistantScope scope, Long recipeId, List<AssistantThread.Message> messages,
                             Instant updatedAt) {
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return ApiResponse.<T>builder()
                .success(true)
                .message(message)
                .data(data)
                .timestamp(LocalDateTime.now())
                .build();
    }
}
