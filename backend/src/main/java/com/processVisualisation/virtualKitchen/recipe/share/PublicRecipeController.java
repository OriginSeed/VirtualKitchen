package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.common.logging.LogAction;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.NoSuchElementException;
import java.util.concurrent.TimeUnit;

/**
 * The signed-out side of recipe sharing (both paths are open in {@code SecurityConfig}):
 * <ul>
 *   <li>{@code GET /api/v1/public/recipes/{token}} — the read-only recipe the app's public page shows;</li>
 *   <li>{@code GET /s/r/{token}} — the URL people post: an HTML page with link-preview tags that sends browsers
 *       on to the app.</li>
 * </ul>
 * A token that doesn't open a public recipe answers 404 either way.
 */
@RestController
@LogAction("publicRecipe")
public class PublicRecipeController {

    private final PublicRecipeService publicRecipeService;
    private final ShareUrls urls;

    public PublicRecipeController(PublicRecipeService publicRecipeService, ShareUrls urls) {
        this.publicRecipeService = publicRecipeService;
        this.urls = urls;
    }

    @GetMapping("/api/v1/public/recipes/{token}")
    public ApiResponse<PublicRecipeDTO> get(@PathVariable String token) {
        return ApiResponse.<PublicRecipeDTO>builder()
                .success(true)
                .message("fetched")
                .data(publicRecipeService.get(token))
                .timestamp(LocalDateTime.now())
                .build();
    }

    @GetMapping(value = ShareUrls.SHARE_PATH + "{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> preview(@PathVariable String token) {
        try {
            PublicRecipeDTO recipe = publicRecipeService.get(token);
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic())
                    .contentType(MediaType.TEXT_HTML)
                    .body(SharePreviewPage.render(recipe, urls.shareUrl(token), urls.appUrl(token)));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.TEXT_HTML)
                    .body(SharePreviewPage.notFound(urls.frontendBaseUrl() + "/"));
        }
    }
}
