package com.processVisualisation.virtualKitchen.ai.nutrition;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Admin API for ingredient nutrition estimates. ADMIN only: enforced by the {@code /api/v1/admin/**} rule
 * in {@code SecurityConfig} and again via {@link CurrentUser#requireAdmin()}. Estimates run in the
 * background and are billed to the requesting admin.
 */
@RestController
@RequestMapping("/api/v1/admin/ingredients")
public class AdminIngredientNutritionController {

    private final IngredientNutritionService nutritionService;

    public AdminIngredientNutritionController(IngredientNutritionService nutritionService) {
        this.nutritionService = nutritionService;
    }

    /** Queues estimates for ingredients that have none (or whose last try failed), up to {@code limit}. */
    @PostMapping("/nutrition/backfill")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> backfill(@RequestParam(defaultValue = "200") int limit) {
        Long adminId = CurrentUser.requireAdmin();
        int queued = nutritionService.requestMissing(adminId, Math.min(Math.max(limit, 1), 1000));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(build(Map.of("queued", queued), queued + " nutrition estimate(s) queued"));
    }

    /** Queues a (re-)estimate for one ingredient; {@code force} replaces an existing AI estimate. */
    @PostMapping("/{ingredientId}/nutrition")
    public ResponseEntity<ApiResponse<Map<String, String>>> estimate(
            @PathVariable Long ingredientId, @RequestParam(defaultValue = "false") boolean force) {
        Long adminId = CurrentUser.requireAdmin();
        IngredientNutritionService.Outcome outcome = nutritionService.request(ingredientId, adminId, force);
        HttpStatus status = switch (outcome) {
            case QUEUED, IN_PROGRESS -> HttpStatus.ACCEPTED;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> HttpStatus.OK;
        };
        return ResponseEntity.status(status).body(build(Map.of("outcome", outcome.name()), outcome.name()));
    }

    private static <T> ApiResponse<T> build(T data, String message) {
        return ApiResponse.<T>builder()
                .success(true)
                .message(message)
                .data(data)
                .timestamp(LocalDateTime.now())
                .build();
    }
}
