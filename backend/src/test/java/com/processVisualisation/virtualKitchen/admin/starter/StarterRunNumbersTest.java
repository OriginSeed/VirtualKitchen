package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Numbers;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Stage;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.ai.platform.analytics.model.AiRequestAnalytics;
import com.processVisualisation.virtualKitchen.ai.platform.analytics.model.AnalyticsStatus;
import com.processVisualisation.virtualKitchen.ai.platform.analytics.model.OperationContext;
import com.processVisualisation.virtualKitchen.ai.platform.credit.AiCreditTransaction;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJob;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** {@link StarterRunNumbers}: adds up what the requests and jobs of a run recorded. */
class StarterRunNumbersTest {

    private static final Instant START = Instant.parse("2026-12-27T10:00:00Z");

    private final MongoTemplate mongo = mock(MongoTemplate.class);

    @Test
    void addsUpTheRun() {
        Dish avial = new Dish("d1", "Avial", null, null);
        avial.setRecipeId(70L);
        avial.moveTo(DishStatus.WRITING, START);
        avial.moveTo(DishStatus.MEDIA, START.plusSeconds(100));
        avial.moveTo(DishStatus.PUBLISHED, START.plusSeconds(600));
        Dish puttu = new Dish("d2", "Puttu", null, null);
        puttu.moveTo(DishStatus.WRITING, START);
        puttu.moveTo(DishStatus.FAILED, START.plusSeconds(50));
        StarterRecipeRun run = new StarterRecipeRun();
        run.setId("run");
        run.setStartedBy(7L);
        run.setDishes(List.of(avial, puttu));
        run.setCreatedAt(START);
        run.setFinishedAt(START.plusSeconds(600));

        AiRequestAnalytics text = request("d1", null, OperationContext.UNKNOWN, 5, 15);
        text.setTotalCost(0.002);
        AiRequestAnalytics failedText = request("d2", null, OperationContext.UNKNOWN, 20, 50);
        failedText.setStatus(AnalyticsStatus.FAILED);
        failedText.setTransportAttempts(3);
        AiRequestAnalytics.Attempt refused = new AiRequestAnalytics.Attempt();
        refused.setHttpStatus(429);
        failedText.setAttempts(List.of(refused, refused, new AiRequestAnalytics.Attempt()));
        AiRequestAnalytics voice = request("w1", "70", OperationContext.STEP_NARRATION, 130, 134);
        voice.setUsedFallback(true);
        voice.setTotalCost(0.001);
        AiRequestAnalytics.OutputRef file = new AiRequestAnalytics.OutputRef();
        file.setSizeBytes(250_000L);
        voice.setOutputRef(file);
        when(mongo.find(any(Query.class), eq(AiRequestAnalytics.class))).thenReturn(List.of(text, failedText, voice));

        RecipeProcessGenerationJob steps = new RecipeProcessGenerationJob();
        steps.setCreatedAt(START.plusSeconds(15));
        steps.setStartedAt(START.plusSeconds(25));
        steps.setCompletedAt(START.plusSeconds(85));
        when(mongo.find(any(Query.class), eq(RecipeProcessGenerationJob.class))).thenReturn(List.of(steps));
        when(mongo.find(any(Query.class), eq(AiCreditTransaction.class)))
                .thenReturn(List.of(credits(-7), credits(-1), credits(2)));

        Numbers numbers = new StarterRunNumbers(mongo).of(run);
        assertThat(numbers.seconds()).isEqualTo(600);
        assertThat(numbers.recipesPerMinute()).isEqualTo(0.1);
        assertThat(numbers.stages()).containsExactly(
                new Stage("Recipe text", 2, 20L, 20L, 30L, 30L),
                new Stage("Steps", 1, 10L, 10L, 60L, 60L),
                new Stage("Pictures", 0, null, null, null, null),
                new Stage("Voice, per step", 1, 30L, 30L, 4L, 4L));
        assertThat(numbers.aiRequests()).isEqualTo(3);
        assertThat(numbers.failedRequests()).isEqualTo(1);
        assertThat(numbers.slowedDown()).isEqualTo(2);
        assertThat(numbers.retries()).isEqualTo(2);
        assertThat(numbers.secondModel()).isEqualTo(1);
        assertThat(numbers.files()).isEqualTo(1);
        assertThat(numbers.storedBytes()).isEqualTo(250_000);
        assertThat(numbers.creditsSpent()).isEqualTo(6);
        assertThat(numbers.dollars()).isEqualTo(0.003);
    }

    private static AiRequestAnalytics request(String correlationId, String recipeId, OperationContext context, int from, int to) {
        AiRequestAnalytics request = new AiRequestAnalytics();
        request.setCorrelationId(correlationId);
        request.setRecipeId(recipeId);
        request.setOperationContext(context);
        request.setStatus(AnalyticsStatus.SUCCEEDED);
        request.setStartedAt(START.plusSeconds(from));
        request.setCompletedAt(START.plusSeconds(to));
        return request;
    }

    private static AiCreditTransaction credits(int amount) {
        AiCreditTransaction transaction = new AiCreditTransaction();
        transaction.setAmount(amount);
        return transaction;
    }
}
