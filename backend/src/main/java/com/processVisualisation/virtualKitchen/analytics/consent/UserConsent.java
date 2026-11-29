package com.processVisualisation.virtualKitchen.analytics.consent;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * A user's current privacy choice, one document per user (the id is the user id). Essential processing (signing in,
 * orders, billing) needs no consent and is not recorded here. Every change is also appended to
 * {@link ConsentLogEntry} as proof of what the user agreed to and when.
 */
@Data
@Document(collection = "user_consents")
public class UserConsent {

    @Id
    private Long userId;

    /** Product usage events (ours) and, once deployed, PostHog events and page views. */
    private boolean analytics;

    /** Session replay and heatmaps. Kept separate because it is more intrusive. */
    private boolean replay;

    /** The privacy policy version the user saw when choosing. A newer version means we ask again. */
    private String policyVersion;

    /** Where the choice was made: {@code banner}, {@code settings} or {@code gpc} (browser Global Privacy Control). */
    private String source;

    private Instant updatedAt;
}
