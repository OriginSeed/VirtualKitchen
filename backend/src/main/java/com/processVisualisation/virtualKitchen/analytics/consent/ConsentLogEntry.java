package com.processVisualisation.virtualKitchen.analytics.consent;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** Append-only record of every consent change: the proof of consent GDPR asks us to be able to show. */
@Data
@Document(collection = "user_consent_log")
public class ConsentLogEntry {

    @Id
    private String id;

    @Indexed
    private Long userId;

    private boolean analytics;
    private boolean replay;
    private String policyVersion;
    private String source;
    private Instant at;
}
