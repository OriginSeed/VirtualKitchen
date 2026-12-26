package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.auth.event.UserDeletedEvent;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.AdminFeedback;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.AdminPage;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.AdminUpdate;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.MyFeedback;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.SubmitRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;

/**
 * Feedback reports: users send them (with optional context and screenshot) and see their own; admins list, read
 * and triage them. A user's reports and screenshots are erased with their account.
 */
@Service
public class FeedbackService {

    private static final Logger log = LoggerFactory.getLogger(FeedbackService.class);

    /** Reports one user may send per hour. */
    static final int MAX_PER_HOUR = 10;
    static final int MAX_SCREENSHOT_BYTES = 2 * 1024 * 1024;
    static final int MAX_CONTEXT_ENTRIES = 15;
    static final int MAX_CONTEXT_VALUE = 300;
    private static final Pattern CONTEXT_KEY = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,39}");
    static final int MAX_PAGE_SIZE = 100;

    private final FeedbackRepository repository;
    private final FeedbackScreenshotStore screenshots;
    private final FeedbackNotifier notifier;
    private final MongoTemplate mongo;

    public FeedbackService(FeedbackRepository repository, FeedbackScreenshotStore screenshots,
                           FeedbackNotifier notifier, MongoTemplate mongo) {
        this.repository = repository;
        this.screenshots = screenshots;
        this.notifier = notifier;
        this.mongo = mongo;
    }

    /**
     * Saves a new report from {@code userId}, with its screenshot if one is attached, and lets admins know.
     *
     * @throws FeedbackRejectedException when the user sent too many reports this hour, or the screenshot isn't a
     *                                   PNG / JPEG / WebP image of at most 2 MB
     */
    public MyFeedback submit(Long userId, SubmitRequest request, MultipartFile screenshot) {
        if (repository.countByUserIdAndCreatedAtAfter(userId, LocalDateTime.now().minusHours(1)) >= MAX_PER_HOUR) {
            throw FeedbackRejectedException.tooMany();
        }
        byte[] image = null;
        String imageType = null;
        if (screenshot != null && !screenshot.isEmpty()) {
            if (screenshot.getSize() > MAX_SCREENSHOT_BYTES) {
                throw FeedbackRejectedException.screenshotTooLarge();
            }
            image = bytesOf(screenshot);
            imageType = imageType(image);
            if (imageType == null) {
                throw FeedbackRejectedException.notAnImage();
            }
        }

        Feedback feedback = new Feedback();
        feedback.setUserId(userId);
        feedback.setType(request.type());
        feedback.setTitle(request.title().trim());
        feedback.setDescription(request.description().trim());
        feedback.setContext(cleanContext(request.context()));
        feedback.setRecipeId(request.recipeId());
        feedback.setStatus(FeedbackStatus.NEW);
        LocalDateTime now = LocalDateTime.now();
        feedback.setCreatedAt(now);
        feedback.setUpdatedAt(now);
        if (image != null) {
            feedback.setAttachmentId(screenshots.store(image, imageType, userId));
            feedback.setAttachmentContentType(imageType);
        }
        Feedback saved = repository.save(feedback);
        log.info("event=feedback_submitted feedbackId={} userId={} type={} screenshot={}",
                saved.getId(), userId, saved.getType(), image != null);
        notifier.notifyNew(saved);
        return MyFeedback.of(saved);
    }

    /** The user's own reports, newest first (at most 50). */
    public List<MyFeedback> mine(Long userId) {
        return repository.findTop50ByUserIdOrderByCreatedAtDesc(userId).stream().map(MyFeedback::of).toList();
    }

    /** One page of the admin inbox, newest first, optionally filtered by type and status. */
    public AdminPage list(List<FeedbackType> types, List<FeedbackStatus> statuses, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        Query query = new Query();
        if (types != null && !types.isEmpty()) {
            query.addCriteria(Criteria.where("type").in(types));
        }
        if (statuses != null && !statuses.isEmpty()) {
            query.addCriteria(Criteria.where("status").in(statuses));
        }
        long total = mongo.count(query, Feedback.class);
        query.with(Sort.by(Sort.Direction.DESC, "createdAt")).skip((long) safePage * safeSize).limit(safeSize);
        List<AdminFeedback> items = mongo.find(query, Feedback.class).stream().map(AdminFeedback::of).toList();
        return new AdminPage(items, total, safePage, safeSize);
    }

    /** @throws NoSuchElementException when there is no such report */
    public AdminFeedback get(String id) {
        return AdminFeedback.of(find(id));
    }

    /** Changes a report's status and/or reply. @throws NoSuchElementException when there is no such report */
    public AdminFeedback update(String id, AdminUpdate update, Long adminId) {
        Feedback feedback = find(id);
        // Only what this admin changed: another one may be answering while this one sets the status.
        Update changes = new Update().set("updatedAt", LocalDateTime.now());
        if (update.status() != null) {
            changes.set("status", update.status());
        }
        if (update.adminReply() != null) {
            String reply = update.adminReply().trim();
            changes.set("adminReply", reply.isEmpty() ? null : reply);
        }
        Feedback saved = mongo.findAndModify(Query.query(Criteria.where("_id").is(feedback.getId())), changes,
                FindAndModifyOptions.options().returnNew(true), Feedback.class);
        if (saved == null) {
            throw new NoSuchElementException("Feedback " + id + " not found");
        }
        log.info("event=feedback_triaged feedbackId={} adminId={} status={}", id, adminId, saved.getStatus());
        return AdminFeedback.of(saved);
    }

    /** The report's screenshot. @throws NoSuchElementException when the report or its screenshot is missing */
    public Screenshot screenshot(String id) {
        Feedback feedback = find(id);
        if (feedback.getAttachmentId() == null) {
            throw new NoSuchElementException("Feedback " + id + " has no screenshot");
        }
        byte[] bytes = screenshots.load(feedback.getAttachmentId())
                .orElseThrow(() -> new NoSuchElementException("Screenshot of feedback " + id + " is missing"));
        return new Screenshot(bytes, feedback.getAttachmentContentType());
    }

    public record Screenshot(byte[] bytes, String contentType) {
    }

    /** A deleted account takes its reports and screenshots with it. */
    @EventListener
    public void onUserDeleted(UserDeletedEvent event) {
        if (event.userId() == null) {
            return;
        }
        List<Feedback> reports = repository.findByUserId(event.userId());
        reports.forEach(report -> screenshots.delete(report.getAttachmentId()));
        long deleted = repository.deleteByUserId(event.userId());
        if (deleted > 0) {
            log.info("event=feedback_erased userId={} count={}", event.userId(), deleted);
        }
    }

    private Feedback find(String id) {
        if (id == null || id.length() > 64) {
            throw new NoSuchElementException("Feedback not found");
        }
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Feedback " + id + " not found"));
    }

    /**
     * Keeps the context the app attached display-only and small: at most 15 entries, simple keys, short string
     * values. Anything else is dropped rather than rejected, so a newer frontend never fails to send a report.
     */
    static Map<String, String> cleanContext(Map<String, String> context) {
        Map<String, String> clean = new LinkedHashMap<>();
        if (context == null) {
            return clean;
        }
        List<Map.Entry<String, String>> entries = new ArrayList<>(context.entrySet());
        for (Map.Entry<String, String> entry : entries) {
            if (clean.size() >= MAX_CONTEXT_ENTRIES) break;
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || value == null || !CONTEXT_KEY.matcher(key).matches()) continue;
            String trimmed = value.trim();
            if (trimmed.isEmpty()) continue;
            clean.put(key, trimmed.length() <= MAX_CONTEXT_VALUE ? trimmed : trimmed.substring(0, MAX_CONTEXT_VALUE));
        }
        return clean;
    }

    /** The image type from the file's first bytes (not the client's claim), or null when it isn't one we accept. */
    static String imageType(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return null;
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') return "image/png";
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') return "image/webp";
        return null;
    }

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
