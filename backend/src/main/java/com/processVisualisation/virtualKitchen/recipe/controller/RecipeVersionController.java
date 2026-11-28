package com.processVisualisation.virtualKitchen.recipe.controller;

import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import com.processVisualisation.virtualKitchen.recipe.dto.CreateRecipeVersionRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeDetailResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeVersionLabelRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeVersionSummaryDTO;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeVersionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A recipe's versions. {@code recipeId} is any version's own id: each version is a recipe document of its own,
 * so every other recipe endpoint already works on one version at a time.
 */
@RestController
@RequestMapping("/api/v1/recipes/{recipeId}/versions")
public class RecipeVersionController {

    private final RecipeVersionService versionService;

    public RecipeVersionController(RecipeVersionService versionService) {
        this.versionService = versionService;
    }

    /** Lists the recipe's versions, oldest first: all of them for the owner, only the main one for anyone else. */
    @GetMapping
    public ApiResponse<List<RecipeVersionSummaryDTO>> list(@PathVariable Long recipeId) {
        return build(versionService.list(recipeId, optionalCurrentUserId()), "fetched");
    }

    /** Adds a version (from the newest version, from this one, or empty). Requires the caller to own the recipe. */
    @PostMapping
    public ApiResponse<RecipeDetailResponseDTO> create(
            @PathVariable Long recipeId,
            @Valid @RequestBody CreateRecipeVersionRequestDTO request
    ) {
        return build(versionService.create(recipeId, currentUserId(), request), "created");
    }

    /** Makes this version the recipe's main version. Requires the caller to own the recipe. */
    @PutMapping("/primary")
    public ApiResponse<List<RecipeVersionSummaryDTO>> setPrimary(@PathVariable Long recipeId) {
        return build(versionService.setPrimary(recipeId, currentUserId()), "updated");
    }

    /** Renames this version; a blank label removes its name. Requires the caller to own the recipe. */
    @PutMapping("/label")
    public ApiResponse<RecipeDetailResponseDTO> rename(
            @PathVariable Long recipeId,
            @Valid @RequestBody RecipeVersionLabelRequestDTO request
    ) {
        return build(versionService.rename(recipeId, currentUserId(), request.getLabel()), "updated");
    }

    /** Deletes this version (not the recipe's last one). Requires the caller to own the recipe. */
    @DeleteMapping
    public ApiResponse<List<RecipeVersionSummaryDTO>> delete(@PathVariable Long recipeId) {
        return build(versionService.delete(recipeId, currentUserId()), "deleted");
    }

    private Long currentUserId() {
        Object principal = SecurityContextHolder.getContext().getAuthentication() != null
                ? SecurityContextHolder.getContext().getAuthentication().getPrincipal()
                : null;
        if (!(principal instanceof Long userId)) {
            throw new AuthException("Authentication required to modify this recipe", HttpStatus.UNAUTHORIZED);
        }
        return userId;
    }

    private Long optionalCurrentUserId() {
        Object principal = SecurityContextHolder.getContext().getAuthentication() != null
                ? SecurityContextHolder.getContext().getAuthentication().getPrincipal()
                : null;
        return principal instanceof Long userId ? userId : null;
    }

    private <T> ApiResponse<T> build(T data, String msg) {
        return ApiResponse.<T>builder()
                .success(true)
                .message(msg)
                .data(data)
                .timestamp(LocalDateTime.now())
                .build();
    }
}
