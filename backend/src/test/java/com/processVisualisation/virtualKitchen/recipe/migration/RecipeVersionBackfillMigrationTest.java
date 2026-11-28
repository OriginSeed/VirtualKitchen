package com.processVisualisation.virtualKitchen.recipe.migration;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.aggregation.Aggregation;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecipeVersionBackfillMigrationTest {

    @Test
    void pendingQuery_matchesOnlyRecipesWithoutAGroup() {
        assertEquals(new Document("versionGroupId", new Document("$exists", false)),
                RecipeVersionBackfillMigration.pendingQuery().getQueryObject());
    }

    @Test
    void backfillUpdate_makesEachRecipeTheFirstMainVersionOfItsOwnGroup() {
        List<Document> pipeline = RecipeVersionBackfillMigration.backfillUpdate()
                .toPipeline(Aggregation.DEFAULT_CONTEXT);

        Document set = new Document();
        pipeline.forEach(stage -> set.putAll(stage.get("$set", Document.class)));
        assertEquals("$_id", set.get("versionGroupId"));
        assertEquals(1, set.get("versionNumber"));
        assertEquals(true, set.get("primaryVersion"));
    }
}
