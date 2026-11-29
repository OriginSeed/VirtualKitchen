package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One quality level of one capability (e.g. image / HIGH), managed from the admin panel: the models in it, the one
 * that serves requests now, the ones tried next when it fails, and the credits one request at this level costs.
 */
@Data
@Document(collection = "ai_quality_tiers")
public class QualityTier {

    /** {@code <CAPABILITY>:<LEVEL>}, e.g. {@code TEXT_TO_IMAGE:HIGH}. */
    @Id
    private String id;

    private AiCapability capability;
    private QualityLevel level;

    /** Credits per request (per image, per text call; for speech, per batch of steps). */
    private int creditCost;

    /** Registry keys of the models in this level. A model sits in at most one level per capability. */
    private List<String> modelKeys = new ArrayList<>();

    /** The model serving this level now; one of {@link #modelKeys}. */
    private String activeModelKey;

    /** Tried in order, at the same price, when the active model is disabled or its provider fails. */
    private List<String> fallbackModelKeys = new ArrayList<>();

    private Long updatedBy;
    private LocalDateTime updatedAt;

    public static String idOf(AiCapability capability, QualityLevel level) {
        return capability.name() + ":" + level.name();
    }

    public QualityTier copy() {
        QualityTier copy = new QualityTier();
        copy.setId(id);
        copy.setCapability(capability);
        copy.setLevel(level);
        copy.setCreditCost(creditCost);
        copy.setModelKeys(new ArrayList<>(modelKeys == null ? List.of() : modelKeys));
        copy.setActiveModelKey(activeModelKey);
        copy.setFallbackModelKeys(new ArrayList<>(fallbackModelKeys == null ? List.of() : fallbackModelKeys));
        copy.setUpdatedBy(updatedBy);
        copy.setUpdatedAt(updatedAt);
        return copy;
    }
}
