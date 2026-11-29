package com.processVisualisation.virtualKitchen.feedback;

import com.mongodb.client.gridfs.model.GridFSFile;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.convert.MongoConverter;
import org.springframework.data.mongodb.gridfs.GridFsTemplate;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Feedback screenshots, kept privately in their own GridFS bucket ({@code feedback_attachments}): they can show
 * personal data, so they never go to the public image storage and are only read back through the admin endpoint.
 * The template is built here rather than declared as a bean, so the application's default {@link GridFsTemplate}
 * stays the only one.
 */
@Component
public class FeedbackScreenshotStore {

    static final String BUCKET = "feedback_attachments";
    private static final Logger log = LoggerFactory.getLogger(FeedbackScreenshotStore.class);

    private final GridFsTemplate gridFs;

    public FeedbackScreenshotStore(MongoDatabaseFactory databaseFactory, MongoConverter converter) {
        this.gridFs = new GridFsTemplate(databaseFactory, converter, BUCKET);
    }

    /** Stores the image and returns its file id. */
    public String store(byte[] bytes, String contentType, Long userId) {
        ObjectId id = gridFs.store(new ByteArrayInputStream(bytes), "feedback-screenshot", contentType,
                new Document("userId", userId));
        return id.toHexString();
    }

    /** The image's bytes, if the file still exists. */
    public Optional<byte[]> load(String fileId) {
        GridFSFile file = gridFs.findOne(query(where("_id").is(new ObjectId(fileId))));
        if (file == null) {
            return Optional.empty();
        }
        try (InputStream in = gridFs.getResource(file).getInputStream()) {
            return Optional.of(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Deletes the file; a failure is logged, never thrown (it only leaves an orphaned blob behind). */
    public void delete(String fileId) {
        if (fileId == null) {
            return;
        }
        try {
            gridFs.delete(query(where("_id").is(new ObjectId(fileId))));
        } catch (RuntimeException e) {
            log.warn("event=feedback_screenshot_delete_failed fileId={} errorType={}", fileId, e.getClass().getSimpleName());
        }
    }
}
