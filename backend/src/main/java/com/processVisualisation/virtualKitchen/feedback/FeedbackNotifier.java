package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.model.UserType;
import com.processVisualisation.virtualKitchen.auth.service.AppMailProperties;
import com.processVisualisation.virtualKitchen.auth.service.ResendEmailClient;
import com.processVisualisation.virtualKitchen.recipe.share.ShareUrls;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Emails admins a short plain-text note about each new feedback report, in the background, through the existing
 * Resend client. Recipients are {@code vk.feedback.notify-emails} when set, else every ADMIN account. The note
 * carries the type, title, the start of the description and a link to the admin inbox; never the reporter's email
 * or name. A failed send is logged and never affects the report itself.
 */
@Component
public class FeedbackNotifier {

    private static final Logger log = LoggerFactory.getLogger(FeedbackNotifier.class);
    static final int EXCERPT = 500;

    private final ResendEmailClient email;
    private final AppMailProperties mail;
    private final MongoTemplate mongo;
    private final ShareUrls urls;
    private final Set<String> configuredRecipients;
    private final boolean enabled;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "feedback-notifier");
        thread.setDaemon(true);
        return thread;
    });

    public FeedbackNotifier(ResendEmailClient email, AppMailProperties mail, MongoTemplate mongo, ShareUrls urls,
                            @Value("${vk.feedback.notify-emails:}") String notifyEmails,
                            @Value("${vk.feedback.notify-enabled:true}") boolean enabled) {
        this.email = email;
        this.mail = mail;
        this.mongo = mongo;
        this.urls = urls;
        this.enabled = enabled;
        this.configuredRecipients = Arrays.stream(notifyEmails == null ? new String[0] : notifyEmails.split(","))
                .map(String::trim)
                .filter(address -> !address.isEmpty())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    /** Queues the note; returns at once. */
    public void notifyNew(Feedback feedback) {
        if (!enabled) {
            return;
        }
        try {
            executor.execute(() -> send(feedback));
        } catch (RejectedExecutionException e) {
            log.warn("event=feedback_notify_skipped reason=executor_closed feedbackId={}", feedback.getId());
        }
    }

    void send(Feedback feedback) {
        List<String> recipients = recipients();
        if (recipients.isEmpty()) {
            log.info("event=feedback_notify_skipped reason=no_recipients feedbackId={}", feedback.getId());
            return;
        }
        String subject = subject(feedback);
        String body = body(feedback, urls.frontendBaseUrl() + "/kitchen/admin/feedback?id=" + feedback.getId());
        int sent = 0;
        for (String recipient : recipients) {
            try {
                email.send(mail.getFrom(), recipient, subject, body);
                sent++;
            } catch (RuntimeException e) {
                log.warn("event=feedback_notify_failed feedbackId={} errorType={}", feedback.getId(), e.getClass().getSimpleName());
            }
        }
        log.info("event=feedback_notified feedbackId={} recipients={} sent={}", feedback.getId(), recipients.size(), sent);
    }

    private List<String> recipients() {
        if (!configuredRecipients.isEmpty()) {
            return List.copyOf(configuredRecipients);
        }
        Query admins = Query.query(Criteria.where("userType").is(UserType.ADMIN));
        admins.fields().include("email");
        return mongo.find(admins, User.class).stream()
                .map(User::getEmail)
                .filter(Objects::nonNull)
                .map(address -> address.trim().toLowerCase(Locale.ROOT))
                .filter(address -> !address.isEmpty())
                .distinct()
                .toList();
    }

    static String subject(Feedback feedback) {
        return "[Virtual Kitchen feedback] " + label(feedback.getType()) + ": " + oneLine(feedback.getTitle(), 80);
    }

    static String body(Feedback feedback, String inboxUrl) {
        String description = feedback.getDescription() == null ? "" : feedback.getDescription().trim();
        if (description.length() > EXCERPT) {
            description = description.substring(0, EXCERPT).trim() + "…";
        }
        StringBuilder text = new StringBuilder()
                .append("New ").append(label(feedback.getType()).toLowerCase(Locale.ROOT)).append(" report\n\n")
                .append("Title: ").append(oneLine(feedback.getTitle(), 200)).append("\n\n")
                .append(description).append("\n\n");
        String page = feedback.getContext() == null ? null : feedback.getContext().get("page");
        if (page != null) {
            text.append("Page: ").append(oneLine(page, 200)).append('\n');
        }
        if (feedback.getAttachmentId() != null) {
            text.append("A screenshot is attached in the inbox.\n");
        }
        return text.append("\nOpen it in the admin inbox: ").append(inboxUrl).append('\n').toString();
    }

    private static String label(FeedbackType type) {
        return switch (type == null ? FeedbackType.OTHER : type) {
            case BUG -> "Bug";
            case IMPROVEMENT -> "Idea";
            case COMPLAINT -> "Complaint";
            case OTHER -> "Feedback";
        };
    }

    private static String oneLine(String text, int max) {
        String line = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return line.length() <= max ? line : line.substring(0, max - 1) + "…";
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
