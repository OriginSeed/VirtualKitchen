package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.logging.LogAction;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/** Gives a signed-in user the public share link of a recipe they can read. */
@RestController
@LogAction("recipeShare")
@RequestMapping("/api/v1/process-templates")
public class RecipeShareController {

    private final RecipeShareService shareService;

    public RecipeShareController(RecipeShareService shareService) {
        this.shareService = shareService;
    }

    /**
     * The recipe's share link, created on first use (the same link for everyone who shares it).
     *
     * @throws java.util.NoSuchElementException 404 when the recipe doesn't exist
     * @throws com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException 403 when the caller can't read it
     * @throws RecipeNotPublicException 409 when it is private
     */
    @PostMapping("/{id}/share-link")
    public ApiResponse<ShareLinkDTO> createLink(@PathVariable Long id) {
        return ApiResponse.<ShareLinkDTO>builder()
                .success(true)
                .message("shared")
                .data(shareService.getOrCreate(id, CurrentUser.requireUserId()))
                .timestamp(LocalDateTime.now())
                .build();
    }
}
