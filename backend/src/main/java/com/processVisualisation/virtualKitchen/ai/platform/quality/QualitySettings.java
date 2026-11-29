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

    /** Narration steps one speech charge covers: {@code ceil(steps / stepsPerCharge) x level cost}. */
    private int speechStepsPerCharge = 5;

    private Long updatedBy;
    private LocalDateTime updatedAt;

    public QualitySettings copy() {
        QualitySettings copy = new QualitySettings();
        copy.setId(id);
        copy.setDefaultLevels(new LinkedHashMap<>(defaultLevels == null ? Map.of() : defaultLevels));
        copy.setSpeechStepsPerCharge(speechStepsPerCharge);
        copy.setUpdatedBy(updatedBy);
        copy.setUpdatedAt(updatedAt);
        return copy;
    }
}
