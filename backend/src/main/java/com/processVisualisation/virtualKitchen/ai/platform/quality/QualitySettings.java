package com.processVisualisation.virtualKitchen.ai.platform.quality;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** The admin's quality-level settings that are not per level: one document, id {@value #GLOBAL}. */
@Data
@Document(collection = "ai_quality_settings")
public class QualitySettings {

    public static final String GLOBAL = "global";

    @Id
    private String id = GLOBAL;

    /** The level a user's requests use until they pick one, keyed by {@code AiCapability#name()}. */
    private Map<String, QualityLevel> defaultLevels = new LinkedHashMap<>();

    /**
     * Narration steps one speech charge covers: {@code ceil(steps / stepsPerCharge) x level cost}; 0 = one charge for
     * a whole recipe's narration.
     */
    private int speechStepsPerCharge = 5;

    /** The {@code ai.quality.seed-version} these levels were seeded from; null = 1 (stored before versions). */
    private Integer seedVersion;

    private Long updatedBy;
    private LocalDateTime updatedAt;

    public QualitySettings copy() {
        QualitySettings copy = new QualitySettings();
        copy.setId(id);
        copy.setDefaultLevels(new LinkedHashMap<>(defaultLevels == null ? Map.of() : defaultLevels));
        copy.setSpeechStepsPerCharge(speechStepsPerCharge);
        copy.setSeedVersion(seedVersion);
        copy.setUpdatedBy(updatedBy);
        copy.setUpdatedAt(updatedAt);
        return copy;
    }
}
