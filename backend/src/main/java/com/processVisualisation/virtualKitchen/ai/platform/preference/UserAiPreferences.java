package com.processVisualisation.virtualKitchen.ai.platform.preference;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A user's own AI model choices, one per capability. A choice is only honoured while the model is still enabled and
 * user-selectable (see {@link PreferredModelResolver}); otherwise the admin's default applies.
 */
@Data
@Document(collection = "user_ai_preferences")
public class UserAiPreferences {

    @Id
    private Long userId;

    /**
     * The user's choice keyed by {@code AiCapability#name()}: a quality level name ({@code "HIGH"}), or — saved before
     * quality levels existed — a registry model key, read as the level that model is in. Missing = the default level.
     */
    private Map<String, String> modelKeys = new LinkedHashMap<>();

    /** Admins only: a specific model per capability, overriding the level. Missing = use the level. */
    private Map<String, String> adminModelKeys = new LinkedHashMap<>();

    private LocalDateTime updatedAt;
}
