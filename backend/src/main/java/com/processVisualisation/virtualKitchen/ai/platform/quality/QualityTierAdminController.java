package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * Admin API for the quality levels: which models are in each capability's LOW / MEDIUM / HIGH, which one is active,
 * its fallbacks, and the level's price. Admin-only twice over: the {@code /api/v1/admin/**} URL rule and
 * {@link CurrentUser#requireAdmin()} in every handler.
 */
@RestController
@RequestMapping("/api/v1/admin/config/quality-tiers")
public class QualityTierAdminController {

    private final QualityTierService service;

    public QualityTierAdminController(QualityTierService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<QualityTierService.AdminView> get() {
        CurrentUser.requireAdmin();
        return ok("Quality levels", service.view());
    }

    @PutMapping("/settings")
    public ApiResponse<QualityTierService.AdminView> updateSettings(@RequestBody QualityTierService.SettingsRequest request) {
        Long adminId = CurrentUser.requireAdmin();
        return ok("Quality settings saved", service.updateSettings(request, adminId));
    }

    @PutMapping("/{capability}/{level}")
    public ApiResponse<QualityTierService.AdminView> updateTier(@PathVariable AiCapability capability,
                                                                @PathVariable QualityLevel level,
                                                                @RequestBody QualityTierService.TierRequest request) {
        Long adminId = CurrentUser.requireAdmin();
        return ok("Quality level saved", service.updateTier(capability, level, request, adminId));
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
