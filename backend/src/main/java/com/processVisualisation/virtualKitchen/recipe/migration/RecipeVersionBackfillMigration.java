package com.processVisualisation.virtualKitchen.recipe.migration;

import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate;
import org.springframework.data.mongodb.core.aggregation.Fields;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Makes every recipe written before versioning the first and main version of its own group:
 * {@code versionGroupId = _id}, {@code versionNumber = 1}, {@code primaryVersion = true}.
 * <p>
 * The app already treats such documents that way when the fields are missing (see
 * {@link RecipeTemplate#groupId()}), so this only makes the stored data say so. Idempotent: it touches only
 * documents with no {@code versionGroupId}. Disable with {@code vk.migrations.recipe-versions.enabled=false}.
 */
@Component
@Order(3)
public class RecipeVersionBackfillMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RecipeVersionBackfillMigration.class);

    private final MongoTemplate mongoTemplate;
    private final boolean enabled;

    public RecipeVersionBackfillMigration(
            MongoTemplate mongoTemplate,
            @Value("${vk.migrations.recipe-versions.enabled:true}") boolean enabled
    ) {
        this.mongoTemplate = mongoTemplate;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        try {
            long migrated = migrate();
            log.info("event=recipe_versions_backfilled recipes={}", migrated);
        } catch (RuntimeException e) {
            log.error("event=recipe_versions_backfill_failed errorType={}", e.getClass().getSimpleName(), e);
        }
    }

    /** @return how many recipes were updated */
    public long migrate() {
        return mongoTemplate.updateMulti(pendingQuery(), backfillUpdate(), RecipeTemplate.class).getModifiedCount();
    }

    /** Recipes not yet in a version group. */
    static Query pendingQuery() {
        return new Query(where("versionGroupId").exists(false));
    }

    /** One update for all of them: each document's group id is its own id. */
    static AggregationUpdate backfillUpdate() {
        return AggregationUpdate.update()
                .set("versionGroupId").toValueOf(Fields.field("_id"))
                .set("versionNumber").toValue(1)
                .set("primaryVersion").toValue(true);
    }
}
