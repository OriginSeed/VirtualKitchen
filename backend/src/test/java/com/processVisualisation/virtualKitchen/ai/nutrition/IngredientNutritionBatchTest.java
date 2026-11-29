package com.processVisualisation.virtualKitchen.ai.nutrition;

import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiJsonResponseSupport;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiResponseService;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionOutcome;
import com.processVisualisation.virtualKitchen.ai.provider.AiClient;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiRequest;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiResponse;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.model.IngredientNutrition;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The batch answer handling of {@link IngredientNutritionService}: matching by id, validation and the one retry. */
class IngredientNutritionBatchTest {

    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");

    private final AiClient client = mock(AiClient.class);
    private final IngredientNutritionService service = service(client);

    @Test
    void oneCallCoversEveryIngredientWhenAllAnswersAreValid() {
        when(client.chat(any())).thenReturn(answer("""
                {"ingredients":[
                  {"id":1,"kcal":360,"proteinG":7,"carbsG":79,"fatG":0.6,"fiberG":1.3,"sodiumMg":5,"alcoholG":0,"confidence":0.9},
                  {"id":2,"kcal":884,"proteinG":0,"carbsG":0,"fatG":100,"fiberG":0,"sodiumMg":0,"alcoholG":0,"confidence":0.95}]}"""));

        IngredientNutritionService.BatchResult result = service.runAttempts(List.of(rice(), oil()), selection());

        assertEquals(List.of(1L, 2L), List.copyOf(result.valid().keySet()));
        assertTrue(result.errors().isEmpty());
        ArgumentCaptor<AiRequest> request = ArgumentCaptor.forClass(AiRequest.class);
        verify(client, times(1)).chat(request.capture());
        assertTrue(request.getValue().getUserPrompt().contains("id 1: Rice"));
        assertTrue(request.getValue().getUserPrompt().contains("id 2: Sunflower oil"));
    }

    @Test
    void retriesOnlyTheMissingAndImplausibleOnesTogether() {
        when(client.chat(any()))
                .thenReturn(answer("""
                        {"ingredients":[
                          {"id":1,"kcal":360,"proteinG":7,"carbsG":79,"fatG":0.6,"fiberG":1.3,"sodiumMg":5,"alcoholG":0,"confidence":0.9},
                          {"id":2,"kcal":100,"proteinG":0,"carbsG":0,"fatG":100,"fiberG":0,"sodiumMg":0,"alcoholG":0,"confidence":0.9}]}"""))
                .thenReturn(answer("""
                        {"ingredients":[
                          {"id":2,"kcal":884,"proteinG":0,"carbsG":0,"fatG":100,"fiberG":0,"sodiumMg":0,"alcoholG":0,"confidence":0.9}]}"""));

        IngredientNutritionService.BatchResult result = service.runAttempts(List.of(rice(), oil(), salt()), selection());

        assertEquals(List.of(1L, 2L), List.copyOf(result.valid().keySet()));
        assertEquals(List.of("missing from the answer"), result.errors().get(3L));
        ArgumentCaptor<AiRequest> request = ArgumentCaptor.forClass(AiRequest.class);
        verify(client, times(2)).chat(request.capture());
        String retry = request.getAllValues().get(1).getUserPrompt();
        assertFalse(retry.contains("id 1: Rice"), "a valid answer is not asked again");
        assertTrue(retry.contains("id 2: Sunflower oil") && retry.contains("doesn't match"));
        assertTrue(retry.contains("id 3: Salt") && retry.contains("missing from the answer"));
    }

    @Test
    void unparseableAnswerRejectsEveryIngredient() {
        IngredientNutritionService.BatchResult result = service.evaluate(List.of(rice(), oil()), "not json");

        assertTrue(result.valid().isEmpty());
        assertEquals(2, result.errors().size());
    }

    @Test
    void manualValuesAndRunningEstimatesAreNeverReclaimed() {
        IngredientNutrition manual = new IngredientNutrition();
        manual.setSource(IngredientNutrition.Source.MANUAL);
        manual.setStatus(IngredientNutrition.Status.READY);
        IngredientNutrition running = new IngredientNutrition();
        running.setStatus(IngredientNutrition.Status.PENDING);
        running.setClaimedAt(NOW.minusSeconds(60));
        IngredientNutrition failedTwice = new IngredientNutrition();
        failedTwice.setStatus(IngredientNutrition.Status.FAILED);
        failedTwice.setAttempts(2);

        assertTrue(service.eligible(null, NOW, false));
        assertFalse(service.eligible(manual, NOW, true));
        assertFalse(service.eligible(running, NOW, false));
        assertTrue(service.eligible(failedTwice, NOW, false));
        failedTwice.setAttempts(3);
        assertFalse(service.eligible(failedTwice, NOW, false));
    }

    private static IngredientNutritionService service(AiClient client) {
        AiClientResolver resolver = mock(AiClientResolver.class);
        when(resolver.resolveTextClient(any())).thenReturn(client);
        return new IngredientNutritionService(null, new IngredientNutritionPromptBuilder(), null, resolver,
                new AiJsonResponseSupport(mock(AiResponseService.class)), null, event -> { }, 1L, null, 3, 20, 900_000L,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static AiResponse answer(String content) {
        AiResponse response = new AiResponse();
        response.setContent(content);
        return response;
    }

    private static ModelSelectionOutcome selection() {
        ModelDefinition model = new ModelDefinition();
        model.setKey("test-model");
        return new ModelSelectionOutcome(model, false, null, null);
    }

    private static Ingredient rice() {
        return ingredient(1L, "Rice", "rice");
    }

    private static Ingredient oil() {
        return ingredient(2L, "Sunflower oil", "oils-fats");
    }

    private static Ingredient salt() {
        return ingredient(3L, "Salt", "salt-seasonings");
    }

    private static Ingredient ingredient(long id, String name, String category) {
        Ingredient ingredient = new Ingredient();
        ingredient.setId(id);
        ingredient.setName(name);
        ingredient.setCategory(category);
        return ingredient;
    }
}
