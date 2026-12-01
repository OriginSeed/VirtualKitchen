package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The starting quality levels ({@code ai.quality.*}). They seed {@code ai_quality_tiers} once, when it is empty;
 * from then on admins own the levels and these values are never written over their edits.
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai.quality")
public class QualityTierProperties {

    /** Per capability, per level: price and models (the first is active, the rest are its fallbacks in order). */
    private Map<AiCapability, Map<QualityLevel, Seed>> tiers = new EnumMap<>(AiCapability.class);

    /** The level a user's requests use until they pick one. */
    private Map<AiCapability, QualityLevel> defaultLevel = new EnumMap<>(AiCapability.class);

    /** Narration steps one speech charge covers; 0 = one charge for a whole recipe's narration. */
    private int speechStepsPerCharge = 5;

    /**
     * Raising it above the stored {@link QualitySettings#getSeedVersion()} replaces the stored levels and settings
     * with these values at the next startup (admin edits to the levels are discarded).
     */
    private int seedVersion = 1;

    @Data
    public static class Seed {
        private int creditCost = 1;
        private List<String> models = new ArrayList<>();
    }
}
