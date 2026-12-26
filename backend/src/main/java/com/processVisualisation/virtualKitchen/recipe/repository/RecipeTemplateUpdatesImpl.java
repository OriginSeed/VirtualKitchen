package com.processVisualisation.virtualKitchen.recipe.repository;

import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/** {@link RecipeTemplateUpdates} for MongoDB: one {@code findAndModify} without upsert. */
class RecipeTemplateUpdatesImpl implements RecipeTemplateUpdates {

    private final MongoTemplate mongoTemplate;

    RecipeTemplateUpdatesImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public Optional<RecipeTemplate> setFields(Long recipeId, Long ownerId, Map<String, Object> fields) {
        return Optional.ofNullable(mongoTemplate.findAndModify(
                Query.query(where("_id").is(recipeId).and("createdBy").is(ownerId)),
                toUpdate(fields, LocalDateTime.now()),
                FindAndModifyOptions.options().returnNew(true),
                RecipeTemplate.class));
    }

    static Update toUpdate(Map<String, Object> fields, LocalDateTime now) {
        Update update = new Update().set("updatedAt", now);
        fields.forEach((field, value) -> {
            if (value == null) {
                update.unset(field);
            } else {
                update.set(field, value);
            }
        });
        return update;
    }
}
