package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Numbers;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Stage;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.ai.assistant.RecipeDraftWriter;
import com.processVisualisation.virtualKitchen.ai.platform.analytics.model.AiRequestAnalytics;
import com.processVisualisation.virtualKitchen.ai.platform.analytics.model.AnalyticsStatus;
import com.processVisualisation.virtualKitchen.ai.platform.analytics.model.OperationContext;
import com.processVisualisation.virtualKitchen.ai.platform.credit.AiCreditTransaction;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditTransactionType;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.RecipeStoryboard;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * What a run measured, so it can serve as a load test: how long recipes waited and were worked on in each stage, how
 * often a provider slowed us down, and what it all took. Read from what is recorded for every AI request and job.
 */
@Component
public class StarterRunNumbers {

    private static final int TOO_MANY_REQUESTS = 429;

    private final MongoTemplate mongoTemplate;

    public StarterRunNumbers(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** One stage's times, gathered in seconds. */
    static final class Times {
        private final String name;
        private final List<Long> waits = new ArrayList<>();
        private final List<Long> works = new ArrayList<>();

        Times(String name) {
            this.name = name;
        }

        /** Leaves out what never started or never ended. */
        void add(Instant queued, Instant started, Instant ended) {
            if (queued != null && started != null && !started.isBefore(queued)) waits.add(Duration.between(queued, started).toSeconds());
            if (started != null && ended != null && !ended.isBefore(started)) works.add(Duration.between(started, ended).toSeconds());
        }

        Stage stage() {
            return new Stage(name, works.size(), typical(waits), slowest(waits), typical(works), slowest(works));
        }

        /** The median, which one very slow request doesn't move. */
        private static Long typical(List<Long> values) {
            return values.isEmpty() ? null : values.stream().sorted().toList().get(values.size() / 2);
        }

        private static Long slowest(List<Long> values) {
            return values.stream().max(Long::compare).orElse(null);
        }
    }

    public Numbers of(StarterRecipeRun run) {
        Instant end = run.getFinishedAt() != null ? run.getFinishedAt() : Instant.now();
        Map<String, Dish> byDishId = new HashMap<>();
        Map<String, Dish> byRecipeId = new HashMap<>();
        for (Dish dish : run.getDishes()) {
            byDishId.put(dish.getDishId(), dish);
            if (dish.getRecipeId() != null) byRecipeId.put(String.valueOf(dish.getRecipeId()), dish);
        }

        Times texts = new Times("Recipe text");
        Times voices = new Times("Voice, per step");
        long failed = 0, slowedDown = 0, retries = 0, secondModel = 0, files = 0, bytes = 0;
        double dollars = 0;
        List<AiRequestAnalytics> requests = requests(run, byDishId.keySet(), byRecipeId.keySet());
        for (AiRequestAnalytics request : requests) {
            if (request.getStatus() == AnalyticsStatus.FAILED || request.getStatus() == AnalyticsStatus.TIMED_OUT) failed++;
            if (request.getAttempts() != null) {
                slowedDown += request.getAttempts().stream().filter(a -> Objects.equals(a.getHttpStatus(), TOO_MANY_REQUESTS)).count();
            }
            if (request.getTransportAttempts() != null) retries += Math.max(0, request.getTransportAttempts() - 1);
            if (Boolean.TRUE.equals(request.getUsedFallback())) secondModel++;
            if (request.getTotalCost() != null) dollars += request.getTotalCost();
            if (request.getOutputRef() != null && request.getOutputRef().getSizeBytes() != null) {
                files++;
                bytes += request.getOutputRef().getSizeBytes();
            }
            if (byDishId.containsKey(request.getCorrelationId())) {
                texts.add(byDishId.get(request.getCorrelationId()).getEnteredAt().get(DishStatus.WRITING.name()),
                        started(request), request.getCompletedAt());
            } else if (request.getOperationContext() == OperationContext.STEP_NARRATION && byRecipeId.containsKey(request.getRecipeId())) {
                voices.add(byRecipeId.get(request.getRecipeId()).getEnteredAt().get(DishStatus.MEDIA.name()),
                        started(request), request.getCompletedAt());
            }
        }

        long seconds = Math.max(1, Duration.between(run.getCreatedAt(), end).toSeconds());
        long made = run.count(DishStatus.PUBLISHED) + run.count(DishStatus.NEEDS_LOOK) + run.count(DishStatus.MADE_PRIVATE);
        return new Numbers(seconds, made * 60.0 / seconds, List.of(texts.stage(), steps(run), pictures(run), voices.stage()),
                requests.size(), failed, slowedDown, retries, secondModel, files, bytes, creditsSpent(run, end), dollars);
    }

    private static Instant started(AiRequestAnalytics request) {
        return request.getStartedAt() != null ? request.getStartedAt() : request.getCreatedAt();
    }

    private List<AiRequestAnalytics> requests(StarterRecipeRun run, Collection<String> dishIds, Collection<String> recipeIds) {
        Query query = Query.query(where("createdAt").gte(run.getCreatedAt()).orOperator(
                where("recipeId").in(recipeIds),
                where("correlationType").is(RecipeDraftWriter.CONTEXT).and("correlationId").in(dishIds)));
        query.fields().include("status", "attempts.httpStatus", "transportAttempts", "usedFallback", "totalCost", "outputRef.sizeBytes",
                "correlationId", "operationContext", "recipeId", "createdAt", "startedAt", "completedAt");
        return mongoTemplate.find(query, AiRequestAnalytics.class);
    }

    private Stage steps(StarterRecipeRun run) {
        Times times = new Times("Steps");
        mongoTemplate.find(jobsOf(run), RecipeProcessGenerationJob.class)
                .forEach(job -> times.add(job.getCreatedAt(), job.getStartedAt(), job.getCompletedAt()));
        return times.stage();
    }

    private Stage pictures(StarterRecipeRun run) {
        Times times = new Times("Pictures");
        mongoTemplate.find(jobsOf(run), RecipeStoryboard.class)
                .forEach(job -> times.add(job.getCreatedAt(), job.getStartedAt(), job.getCompletedAt()));
        return times.stage();
    }

    private static Query jobsOf(StarterRecipeRun run) {
        Query query = Query.query(where("recipeId").in(run.getDishes().stream().map(Dish::getRecipeId).filter(Objects::nonNull).toList())
                .and("bulkRunId").is(run.getId()));
        query.fields().include("createdAt", "startedAt", "completedAt");
        return query;
    }

    /** Everything the account spent while the run was going on, less what was given back. */
    private long creditsSpent(StarterRecipeRun run, Instant end) {
        Query query = Query.query(where("userId").is(run.getStartedBy())
                .and("type").in(CreditTransactionType.RESERVE, CreditTransactionType.RELEASE)
                .and("createdAt").gte(local(run.getCreatedAt())).lte(local(end)));
        query.fields().include("amount");
        return -mongoTemplate.find(query, AiCreditTransaction.class).stream().mapToLong(AiCreditTransaction::getAmount).sum();
    }

    private static LocalDateTime local(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }
}
