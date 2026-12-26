package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Status;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.model.StepNarration;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.model.StepNarrationStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.RecipeStoryboard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Reads and writes starter runs. A run is changed from several places at once (the runner, the threads writing recipe
 * texts, the admin's buttons), so every write touches only its own part of the document: one dish, or the status.
 */
@Component
public class StarterRecipeRunStore {

    /** Runs shown on the page. */
    private static final int LISTED = 20;
    private static final List<DishStatus> UNFINISHED =
            List.of(DishStatus.WAITING, DishStatus.WRITING, DishStatus.STEPS, DishStatus.MEDIA);
    private static final List<DishStatus> IN_PROGRESS = List.of(DishStatus.WRITING, DishStatus.STEPS, DishStatus.MEDIA);

    private final MongoTemplate mongoTemplate;
    private final String activeKey;

    @Autowired
    public StarterRecipeRunStore(MongoTemplate mongoTemplate) {
        this(mongoTemplate, StarterRecipeRun.ACTIVE);
    }

    /** @param activeKey another one lets a test use the real database without meeting a real run */
    StarterRecipeRunStore(MongoTemplate mongoTemplate, String activeKey) {
        this.mongoTemplate = mongoTemplate;
        this.activeKey = activeKey;
    }

    /** @throws org.springframework.dao.DuplicateKeyException when the id was used, or another run is going on */
    public void insert(StarterRecipeRun run) {
        mongoTemplate.insert(run);
    }

    public Optional<StarterRecipeRun> find(String runId) {
        return Optional.ofNullable(mongoTemplate.findById(runId, StarterRecipeRun.class));
    }

    /** The latest runs, newest first. */
    public List<StarterRecipeRun> latest() {
        return mongoTemplate.find(new Query().with(Sort.by(Sort.Direction.DESC, "createdAt")).limit(LISTED), StarterRecipeRun.class);
    }

    /** The run that is going on, when no other server is moving it on right now. */
    public Optional<StarterRecipeRun> claimActive(String owner, Duration lease) {
        Instant now = Instant.now();
        return Optional.ofNullable(mongoTemplate.findAndModify(
                Query.query(where("activeKey").is(activeKey).orOperator(
                        where("leaseOwner").is(owner), where("leaseUntil").is(null), where("leaseUntil").lt(now))),
                new Update().set("leaseOwner", owner).set("leaseUntil", now.plus(lease)),
                FindAndModifyOptions.options().returnNew(true), StarterRecipeRun.class));
    }

    /** @return false when another server has taken the run over */
    public boolean renew(String runId, String owner, Duration lease) {
        return mongoTemplate.updateFirst(Query.query(where("_id").is(runId).and("leaseOwner").is(owner)),
                new Update().set("leaseUntil", Instant.now().plus(lease)), StarterRecipeRun.class).getMatchedCount() == 1;
    }

    public void saveDish(String runId, Dish dish) {
        mongoTemplate.updateFirst(Query.query(where("_id").is(runId).and("dishes.dishId").is(dish.getDishId())),
                new Update().set("dishes.$", dish).set("updatedAt", Instant.now()), StarterRecipeRun.class);
    }

    public boolean isRunning(String runId) {
        return mongoTemplate.exists(Query.query(where("_id").is(runId).and("status").is(Status.RUNNING)), StarterRecipeRun.class);
    }

    /**
     * Changes the run's status when it still has one of {@code from}, and marks it as going on.
     *
     * @return false when it had another status by now
     * @throws org.springframework.dao.DuplicateKeyException when another run is going on
     */
    public boolean changeStatus(String runId, Collection<Status> from, Status to, String pauseReason) {
        return mongoTemplate.updateFirst(Query.query(where("_id").is(runId).and("status").in(from)),
                new Update().set("status", to).set("pauseReason", pauseReason).set("activeKey", activeKey)
                        .set("updatedAt", Instant.now()).unset("finishedAt"),
                StarterRecipeRun.class).getMatchedCount() == 1;
    }

    /**
     * Puts a closed run back to work with its dishes as given, in one write: nobody else changes a closed run.
     *
     * @return false when it was reopened by now
     * @throws org.springframework.dao.DuplicateKeyException when another run is going on
     */
    public boolean reopen(StarterRecipeRun run, Status status) {
        return mongoTemplate.updateFirst(Query.query(where("_id").is(run.getId()).and("activeKey").is(null)),
                new Update().set("status", status).set("dishes", run.getDishes()).set("activeKey", activeKey)
                        .set("updatedAt", Instant.now()).unset("finishedAt"),
                StarterRecipeRun.class).getMatchedCount() == 1;
    }

    /**
     * Closes the run once nothing is left to do: every dish is done, or it was stopped and nothing is in progress.
     *
     * @return true when this call closed it
     */
    public boolean closeIfDone(String runId) {
        Instant now = Instant.now();
        boolean finished = mongoTemplate.updateFirst(
                Query.query(where("_id").is(runId).and("activeKey").is(activeKey)
                        .and("dishes.status").nin(UNFINISHED)),
                closed(now).set("status", Status.FINISHED).unset("pauseReason"), StarterRecipeRun.class).getModifiedCount() == 1;
        return finished || mongoTemplate.updateFirst(
                Query.query(where("_id").is(runId).and("activeKey").is(activeKey)
                        .and("status").is(Status.STOPPED).and("dishes.status").nin(IN_PROGRESS)),
                closed(now), StarterRecipeRun.class).getModifiedCount() == 1;
    }

    private static Update closed(Instant now) {
        return new Update().unset("activeKey").unset("leaseOwner").unset("leaseUntil").set("finishedAt", now).set("updatedAt", now);
    }

    /** Which of these recipes AI is still working on, so the runner only looks closely at the others. */
    public Set<Long> recipesAtWork(Collection<Long> recipeIds) {
        Set<Long> atWork = new HashSet<>();
        if (recipeIds.isEmpty()) return atWork;
        for (Class<?> type : List.of(RecipeProcessGenerationJob.class, RecipeStoryboard.class)) {
            atWork.addAll(mongoTemplate.findDistinct(Query.query(where("recipeId").in(recipeIds)
                    .and("status").in("QUEUED", "IN_PROGRESS")), "recipeId", type, Long.class));
        }
        atWork.addAll(mongoTemplate.findDistinct(Query.query(where("recipeId").in(recipeIds)
                .and("status").is(StepNarrationStatus.GENERATING).and("leaseUntil").gt(Instant.now())),
                "recipeId", StepNarration.class, Long.class));
        return atWork;
    }
}
