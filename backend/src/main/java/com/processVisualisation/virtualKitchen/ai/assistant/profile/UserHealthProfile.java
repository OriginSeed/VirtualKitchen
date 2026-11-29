package com.processVisualisation.virtualKitchen.ai.assistant.profile;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A user's own diet and health notes (Account Settings → Diet &amp; health). The recipe assistant adds them to its
 * prompt while {@link #useInAi} is on, so its answers and suggested improvements fit the user. Values are short
 * labels chosen from the app's presets or typed by the user; nothing here is verified medical information.
 */
@Data
@Document(collection = "user_health_profiles")
public class UserHealthProfile {

    @Id
    private Long userId;

    /** One of {@link HealthProfileService#DIET_PATTERNS}; null = no particular diet. */
    private String dietPattern;

    /** Foods the user must avoid, such as "peanuts" or "shellfish". The assistant treats them as hard limits. */
    private List<String> allergies = new ArrayList<>();

    /** Health conditions the user chose to share, such as "diabetes" or "hypertension". */
    private List<String> conditions = new ArrayList<>();

    /** What the user is aiming for, such as "high protein" or "low sodium". */
    private List<String> goals = new ArrayList<>();

    /** A daily calorie target, or null. */
    private Integer dailyCalorieTarget;

    /** Free notes, such as "I don't like coriander". */
    private String notes;

    /** Whether the assistant may send this profile to the AI provider with each chat message. */
    private boolean useInAi = true;

    private LocalDateTime updatedAt;
}
