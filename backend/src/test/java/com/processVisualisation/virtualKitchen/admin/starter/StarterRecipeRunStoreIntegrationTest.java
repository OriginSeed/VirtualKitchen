package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Status;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.RecipeStoryboard;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.StoryboardStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * The run store's writes against the MongoDB the test context is configured with, on throw-away runs that are removed
 * afterwards. They have their own active key, so they never meet a real run.
 */
@SpringBootTest
class StarterRecipeRunStoreIntegrationTest {

    private static final Duration LEASE = Duration.ofSeconds(30);

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private StarterRunNumbers numbers;

    private final String activeKey = "test-" + UUID.randomUUID();
    private final Long recipeId = -ThreadLocalRandom.current().nextLong(1_000_000_000L, 2_000_000_000L);
    private StarterRecipeRunStore store;

    @BeforeEach
    void setUp() {
        store = new StarterRecipeRunStore(mongoTemplate, activeKey);
    }

    @AfterEach
    void cleanUp() {
        mongoTemplate.remove(Query.query(where("startedBy").is(recipeId)), StarterRecipeRun.class);
        mongoTemplate.remove(Query.query(where("recipeId").is(recipeId)), RecipeStoryboard.class);
    }

    @Test
    void oneRunFromStartToEnd() {
        StarterRecipeRun run = run(dish("a", DishStatus.WAITING), dish("b", DishStatus.WAITING));
        store.insert(run);
        assertThatThrownBy(() -> store.insert(run(dish("c", DishStatus.WAITING)))).isInstanceOf(DuplicateKeyException.class);

        // One server at a time, and the same one again.
        assertThat(store.claimActive("server-1", LEASE)).get().extracting(StarterRecipeRun::getId).isEqualTo(run.getId());
        assertThat(store.claimActive("server-2", LEASE)).isEmpty();
        assertThat(store.claimActive("server-1", LEASE)).isPresent();
        assertThat(store.renew(run.getId(), "server-1", Duration.ZERO)).isTrue();
        assertThat(store.claimActive("server-2", LEASE)).isPresent();
        assertThat(store.renew(run.getId(), "server-1", LEASE)).isFalse();

        // Two dishes saved from two copies of the run: neither undoes the other.
        Dish a = store.find(run.getId()).orElseThrow().getDishes().get(0);
        Dish b = store.find(run.getId()).orElseThrow().getDishes().get(1);
        a.moveTo(DishStatus.PUBLISHED, Instant.now());
        b.moveTo(DishStatus.MEDIA, Instant.now());
        store.saveDish(run.getId(), a);
        store.saveDish(run.getId(), b);
        StarterRecipeRun stored = store.find(run.getId()).orElseThrow();
        assertThat(stored.getDishes()).extracting(Dish::getStatus).containsExactly(DishStatus.PUBLISHED, DishStatus.MEDIA);
        assertThat(stored.getDishes().get(1).enteredStatusAt()).isNotNull();

        assertThat(store.closeIfDone(run.getId())).isFalse();
        b.moveTo(DishStatus.FAILED, Instant.now());
        store.saveDish(run.getId(), b);
        assertThat(store.closeIfDone(run.getId())).isTrue();
        StarterRecipeRun closed = store.find(run.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(Status.FINISHED);
        assertThat(closed.getActiveKey()).isNull();
        assertThat(closed.getFinishedAt()).isNotNull();
        assertThat(store.claimActive("server-2", LEASE)).isEmpty();

        // Trying again reopens it, unless another run has started since.
        StarterRecipeRun next = run(dish("d", DishStatus.WAITING));
        store.insert(next);
        assertThatThrownBy(() -> store.reopen(closed, Status.RUNNING)).isInstanceOf(DuplicateKeyException.class);
        mongoTemplate.remove(next);
        closed.getDishes().get(1).moveTo(DishStatus.WRITING, Instant.now());
        assertThat(store.reopen(closed, Status.RUNNING)).isTrue();
        assertThat(store.reopen(closed, Status.RUNNING)).isFalse();
        assertThat(store.find(run.getId()).orElseThrow().count(DishStatus.WRITING)).isEqualTo(1);
    }

    @Test
    void aStoppedRunClosesWithDishesStillWaiting_andCanGoOn() {
        StarterRecipeRun run = run(dish("a", DishStatus.STEPS), dish("b", DishStatus.WAITING));
        store.insert(run);
        assertThat(store.changeStatus(run.getId(), List.of(Status.PAUSED), Status.STOPPED, null)).isFalse();
        assertThat(store.changeStatus(run.getId(), List.of(Status.RUNNING), Status.STOPPED, null)).isTrue();
        assertThat(store.isRunning(run.getId())).isFalse();
        assertThat(store.closeIfDone(run.getId())).isFalse();

        run.getDishes().get(0).moveTo(DishStatus.PUBLISHED, Instant.now());
        store.saveDish(run.getId(), run.getDishes().get(0));
        assertThat(store.closeIfDone(run.getId())).isTrue();
        assertThat(store.find(run.getId()).orElseThrow().getStatus()).isEqualTo(Status.STOPPED);

        assertThat(store.changeStatus(run.getId(), List.of(Status.STOPPED), Status.RUNNING, null)).isTrue();
        assertThat(store.claimActive("server-1", LEASE)).isPresent();
        assertThat(store.closeIfDone(run.getId())).isFalse();
    }

    @Test
    void knowsWhichRecipesAreWorkedOn() {
        RecipeStoryboard job = new RecipeStoryboard();
        job.setId(UUID.randomUUID().toString());
        job.setRecipeId(recipeId);
        job.setStatus(StoryboardStatus.QUEUED);
        mongoTemplate.insert(job);
        assertThat(store.recipesAtWork(List.of(recipeId, recipeId - 1))).containsExactly(recipeId);

        job.setStatus(StoryboardStatus.COMPLETED);
        mongoTemplate.save(job);
        assertThat(store.recipesAtWork(List.of(recipeId, recipeId - 1))).isEmpty();
    }

    @Test
    void theNumbersOfARunThatMadeNothingAreZero() {
        Dish failed = dish("a", DishStatus.FAILED);
        failed.setRecipeId(recipeId);
        StarterRecipeDtos.Numbers result = numbers.of(run(failed));
        assertThat(result.aiRequests()).isZero();
        assertThat(result.creditsSpent()).isZero();
        assertThat(result.stages()).hasSize(4).allSatisfy(stage -> assertThat(stage.typicalWork()).isNull());
    }

    private StarterRecipeRun run(Dish... dishes) {
        StarterRecipeRun run = new StarterRecipeRun();
        run.setId(UUID.randomUUID().toString());
        run.setStartedBy(recipeId);
        run.setCountry("Test");
        run.setStatus(Status.RUNNING);
        run.setActiveKey(activeKey);
        run.setCreatedAt(Instant.now());
        run.setDishes(List.of(dishes));
        return run;
    }

    private static Dish dish(String id, DishStatus status) {
        Dish dish = new Dish(id, "Dish " + id, null, null);
        dish.moveTo(status, Instant.now());
        return dish;
    }
}
