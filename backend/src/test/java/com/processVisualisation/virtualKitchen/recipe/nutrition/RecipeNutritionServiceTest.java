package com.processVisualisation.virtualKitchen.recipe.nutrition;

import com.processVisualisation.virtualKitchen.common.concurrent.NamedTask;
import com.processVisualisation.virtualKitchen.common.concurrent.TaskPool;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.store.catalog.IngredientNutritionMissingEvent;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecipeNutritionServiceTest {

    private final MongoTemplate mongoTemplate = mock(MongoTemplate.class);
    private final ProcessRepository processes = mock(ProcessRepository.class);
    private final IngredientRepository ingredients = mock(IngredientRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TaskPool recalculations = mock(TaskPool.class);
    private final RecipeNutritionService service = new RecipeNutritionService(mongoTemplate, processes, ingredients,
            UnitConversionService.withDefaults(), mock(TaskPool.class), recalculations, events, false);

    @BeforeEach
    void recipeExists() {
        when(mongoTemplate.findOne(any(), eq(RecipeTemplate.class))).thenReturn(new RecipeTemplate());
    }

    @Test
    void asksForEstimatesOfWhatIsMissingButNeverForWater() {
        when(processes.findByRecipeId(30L)).thenReturn(List.of(process("1", "2")));
        when(ingredients.findAllById(any())).thenReturn(List.of(ingredient(1, "Water"), ingredient(2, "Mustard Seeds")));

        service.recompute(30L);

        verify(events).publishEvent(new IngredientNutritionMissingEvent(30L, Set.of(2L)));
    }

    @Test
    void asksForNothingWhenOnlyWaterHasNoValues() {
        when(processes.findByRecipeId(30L)).thenReturn(List.of(process("1")));
        when(ingredients.findAllById(any())).thenReturn(List.of(ingredient(1, "Water")));

        service.recompute(30L);

        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void startupRecalculatesRecipesThatStillListWaterAsMissing() {
        TaskPool pool = mock(TaskPool.class);
        RecipeTemplate old = new RecipeTemplate();
        old.setId(30L);
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        when(mongoTemplate.find(query.capture(), eq(RecipeTemplate.class))).thenReturn(List.of(old));

        new RecipeNutritionService(mongoTemplate, processes, ingredients,
                UnitConversionService.withDefaults(), pool, mock(TaskPool.class), events, true).onStartup();

        verify(pool).submit(any());
        List<org.bson.Document> anyOf = query.getValue().getQueryObject().getList("$or", org.bson.Document.class);
        org.bson.Document water = anyOf.get(2).get("derivedNutrition.skipped", org.bson.Document.class)
                .get("$elemMatch", org.bson.Document.class);
        assertEquals("NUTRITION_UNAVAILABLE", water.get("reason"));
        Pattern name = (Pattern) water.get("name");
        assertTrue(name.matcher("Water").find());
        assertTrue(name.matcher("Ice Cubes").find());
        assertFalse(name.matcher("Coconut Water").find());
        assertFalse(name.matcher("Rice").find());
    }

    @Test
    void savesInQuickSuccessionShareOneRecalculationInTheBackground() {
        service.onInputsChanged(new RecipeNutritionInputsChangedEvent(30L));
        service.onInputsChanged(new RecipeNutritionInputsChangedEvent(30L));
        service.onInputsChanged(new RecipeNutritionInputsChangedEvent(31L));

        ArgumentCaptor<NamedTask<Object>> tasks = ArgumentCaptor.captor();
        verify(recalculations, org.mockito.Mockito.times(2)).submit(tasks.capture());
        verify(processes, never()).findByRecipeId(any());

        // Running it frees the recipe for the next save's recalculation.
        assertDoesNotThrow(() -> tasks.getAllValues().get(0).task().execute());
        verify(processes).findByRecipeId(30L);
        service.onInputsChanged(new RecipeNutritionInputsChangedEvent(30L));
        verify(recalculations, org.mockito.Mockito.times(3)).submit(any());
    }

    @Test
    void aChangeOfServingsIsCalculatedBeforeTheAnswer() {
        service.onInputsChanged(new RecipeNutritionInputsChangedEvent(30L, true));

        verify(processes).findByRecipeId(30L);
        verify(recalculations, never()).submit(any());
    }

    private static Ingredient ingredient(long id, String name) {
        Ingredient ingredient = new Ingredient();
        ingredient.setId(id);
        ingredient.setName(name);
        return ingredient;
    }

    private static Process process(String... ingredientIds) {
        Process.ProcessNode node = new Process.ProcessNode();
        node.setId("s1");
        node.setKind(ProcessNodeKind.STEP);
        List<Map<String, Object>> lines = java.util.Arrays.stream(ingredientIds)
                .map(id -> Map.<String, Object>of("ingredientId", id, "quantity", 1, "unit", "tsp")).toList();
        node.setData(Map.of("step", Map.of("action", "mix", "actionOn", Map.of("ingredients", lines))));
        Process process = new Process();
        process.setId(1L);
        process.setRecipeId(30L);
        process.setNodes(List.of(node));
        return process;
    }
}
