package com.processVisualisation.virtualKitchen.recipe.repository;

import com.processVisualisation.virtualKitchen.recipe.model.Process;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/** {@link ProcessUpdates} for MongoDB: one conditional update, without upsert. */
class ProcessUpdatesImpl implements ProcessUpdates {

    private final MongoTemplate mongoTemplate;

    ProcessUpdatesImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public boolean saveContent(Process process) {
        process.setUpdatedAt(LocalDateTime.now());
        return mongoTemplate.updateFirst(unchangedPictures(process), content(process), Process.class).getMatchedCount() == 1;
    }

    /** A process nobody has drawn pictures for has no version stored: null matches a missing field too. */
    static Query unchangedPictures(Process process) {
        return Query.query(where("_id").is(process.getId()).and("picturesVersion").is(process.getPicturesVersion()));
    }

    static Update content(Process process) {
        Update update = new Update();
        set(update, "name", process.getName());
        set(update, "description", process.getDescription());
        set(update, "nodes", process.getNodes());
        set(update, "edges", process.getEdges());
        set(update, "viewport", process.getViewport());
        return update.set("updatedAt", process.getUpdatedAt());
    }

    private static void set(Update update, String field, Object value) {
        if (value == null) {
            update.unset(field);
        } else {
            update.set(field, value);
        }
    }
}
