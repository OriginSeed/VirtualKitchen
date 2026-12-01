package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * The quality levels users choose from: per capability, each level's price and what one charge covers. Never names
 * models or providers; those are the admins' business.
 */
@RestController
@RequestMapping("/api/v1/ai/quality-tiers")
public class QualityTierController {

    static final List<AiCapability> CHOOSABLE =
            List.of(AiCapability.TEXT_TO_TEXT, AiCapability.TEXT_TO_IMAGE, AiCapability.TEXT_TO_SPEECH);

    private final QualityTierRegistry registry;

    public QualityTierController(QualityTierRegistry registry) {
        this.registry = registry;
    }

    @GetMapping
    public ApiResponse<QualityTiersView> get() {
        List<CapabilityTiers> capabilities = new ArrayList<>();
        for (AiCapability capability : CHOOSABLE) {
            List<LevelView> levels = new ArrayList<>();
            for (QualityLevel level : QualityLevel.values()) {
                registry.tier(capability, level).ifPresent(tier -> levels.add(new LevelView(level,
                        tier.getCreditCost(), chargeUnit(capability), !registry.chainFor(capability, level).isEmpty())));
            }
            capabilities.add(new CapabilityTiers(capability, registry.defaultLevel(capability), levels));
        }
        return ApiResponse.<QualityTiersView>builder()
                .success(true)
                .message("AI quality levels")
                .data(new QualityTiersView(capabilities, registry.speechStepsPerCharge()))
                .timestamp(LocalDateTime.now())
                .build();
    }

    private String chargeUnit(AiCapability capability) {
        return switch (capability) {
            case TEXT_TO_TEXT -> "request";
            case TEXT_TO_IMAGE -> "image";
            case TEXT_TO_SPEECH -> registry.speechStepsPerCharge() == 0 ? "recipe"
                    : registry.speechStepsPerCharge() == 1 ? "step"
                    : registry.speechStepsPerCharge() + " steps";
        };
    }

    /** @param available false while every model of the level is disabled (requests then use a lower level) */
    public record LevelView(QualityLevel level, int creditCost, String chargeUnit, boolean available) {
    }

    public record CapabilityTiers(AiCapability capability, QualityLevel defaultLevel, List<LevelView> levels) {
    }

    public record QualityTiersView(List<CapabilityTiers> capabilities, int speechStepsPerCharge) {
    }
}
