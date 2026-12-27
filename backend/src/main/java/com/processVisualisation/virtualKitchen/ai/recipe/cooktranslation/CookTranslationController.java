package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import com.processVisualisation.virtualKitchen.ai.recipe.narration.dto.StepNarrationResponseDTO;
import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/** A recipe's Cook mode texts in Telugu or Hindi. */
@RestController
@RequestMapping("/api/v1/recipes/{recipeId}/cook-translations/{language}")
public class CookTranslationController {

    private final CookTranslationService service;

    public CookTranslationController(CookTranslationService service) {
        this.service = service;
    }

    /** The texts, or what is missing. Never makes anything. */
    @GetMapping
    public ApiResponse<CookTranslationDTO> get(@PathVariable Long recipeId, @PathVariable String language) {
        return build(service.get(currentUserId(), recipeId, CookLanguage.of(language)), "Cook mode translation");
    }

    /** The steps' voice in the language, for those that have one. Never makes anything. */
    @GetMapping("/voice")
    public ApiResponse<List<StepNarrationResponseDTO>> voice(@PathVariable Long recipeId, @PathVariable String language) {
        return build(service.voice(currentUserId(), recipeId, CookLanguage.of(language)), "Cook mode voice");
    }

    /** Makes or updates the texts, then starts their voice (recipe owner only). */
    @PostMapping
    public ApiResponse<CookTranslationDTO> ensure(@PathVariable Long recipeId, @PathVariable String language) {
        return build(service.ensure(currentUserId(), recipeId, CookLanguage.of(language)), "Cook mode translation requested");
    }

    private static Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Long userId)) {
            throw new AuthException("Authentication required for Cook mode translations", HttpStatus.UNAUTHORIZED);
        }
        return userId;
    }

    private static <T> ApiResponse<T> build(T data, String message) {
        return ApiResponse.<T>builder().success(true).message(message).data(data).timestamp(LocalDateTime.now()).build();
    }
}
