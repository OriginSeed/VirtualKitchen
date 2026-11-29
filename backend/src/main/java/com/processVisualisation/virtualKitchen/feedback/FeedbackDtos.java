package com.processVisualisation.virtualKitchen.feedback;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Request and response shapes of the feedback endpoints. */
public final class FeedbackDtos {

    /** Longest feedback title (mirrored in the frontend's inputLimits.ts). */
    public static final int TITLE_MAX = 120;
    /** Longest feedback description. */
    public static final int DESCRIPTION_MAX = 4000;
    /** Longest admin reply. */
    public static final int REPLY_MAX = 2000;

    private FeedbackDtos() {
    }

    /** A new report (the {@code report} part of the multipart request). */
    public record SubmitRequest(
            @NotNull(message = "Choose what kind of feedback this is.") FeedbackType type,
            @NotBlank(message = "Add a short title.")
            @Size(max = TITLE_MAX, message = "Keep the title under " + TITLE_MAX + " characters.") String title,
            @NotBlank(message = "Describe what happened or what you'd like.")
            @Size(max = DESCRIPTION_MAX, message = "Keep the description under " + DESCRIPTION_MAX + " characters.") String description,
            Map<String, String> context,
            @Positive Long recipeId) {
    }

    /** A report as its author sees it. */
    public record MyFeedback(String id, FeedbackType type, String title, String description, FeedbackStatus status,
                             String adminReply, boolean hasScreenshot, LocalDateTime createdAt,
                             LocalDateTime updatedAt) {

        static MyFeedback of(Feedback feedback) {
            return new MyFeedback(feedback.getId(), feedback.getType(), feedback.getTitle(), feedback.getDescription(),
                    feedback.getStatus(), feedback.getAdminReply(), feedback.getAttachmentId() != null,
                    feedback.getCreatedAt(), feedback.getUpdatedAt());
        }
    }

    /** A report as an admin sees it: everything but the reporter's personal details (the user id only). */
    public record AdminFeedback(String id, Long userId, FeedbackType type, String title, String description,
                                Map<String, String> context, Long recipeId, boolean hasScreenshot,
                                FeedbackStatus status, String adminReply, LocalDateTime createdAt,
                                LocalDateTime updatedAt) {

        static AdminFeedback of(Feedback feedback) {
            return new AdminFeedback(feedback.getId(), feedback.getUserId(), feedback.getType(), feedback.getTitle(),
                    feedback.getDescription(), feedback.getContext(), feedback.getRecipeId(),
                    feedback.getAttachmentId() != null, feedback.getStatus(), feedback.getAdminReply(),
                    feedback.getCreatedAt(), feedback.getUpdatedAt());
        }
    }

    /** One page of the admin inbox, newest first, with how many reports match in total. */
    public record AdminPage(List<AdminFeedback> items, long total, int page, int size) {
    }

    /** An admin's triage change; null fields are left as they are. */
    public record AdminUpdate(
            FeedbackStatus status,
            @Size(max = REPLY_MAX, message = "Keep the reply under " + REPLY_MAX + " characters.") String adminReply) {
    }
}
