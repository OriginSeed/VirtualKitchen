package com.processVisualisation.virtualKitchen.feedback;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A report a signed-in user sent from the app: a bug, an improvement idea, a complaint or anything else, with the
 * context the app attached (page, device category...) and an optional screenshot kept privately in GridFS. Admins
 * triage it (status, reply); the reporter sees the status and reply under Settings.
 */
@Data
@Document(collection = "feedback")
@CompoundIndexes({
        @CompoundIndex(name = "status_created", def = "{'status': 1, 'createdAt': -1}"),
        @CompoundIndex(name = "user_created", def = "{'userId': 1, 'createdAt': -1}")
})
public class Feedback {

    @Id
    private String id;

    private Long userId;

    private FeedbackType type;

    private String title;

    private String description;

    /** Display-only context the app attached; short string values (see {@link FeedbackService#cleanContext}). */
    private Map<String, String> context = new LinkedHashMap<>();

    /** The recipe the report is about, when sent from a recipe. */
    private Long recipeId;

    /** The screenshot's GridFS file id; null without one. */
    private String attachmentId;

    private String attachmentContentType;

    private FeedbackStatus status = FeedbackStatus.NEW;

    /** The admin's answer, shown to the reporter. */
    private String adminReply;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
