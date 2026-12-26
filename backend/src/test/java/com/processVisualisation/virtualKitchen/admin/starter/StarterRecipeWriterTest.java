package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.ai.assistant.AssistantReplyException;
import com.processVisualisation.virtualKitchen.ai.assistant.RecipeDraftWriter;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread.DraftIngredient;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread.RecipeDraft;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiQueueFullException;
import com.processVisualisation.virtualKitchen.ai.recipe.BulkAiRun;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowCreateRequestDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowResponseDTO;
import com.processVisualisation.virtualKitchen.common.concurrent.NamedTask;
import com.processVisualisation.virtualKitchen.common.concurrent.TaskPool;
import com.processVisualisation.virtualKitchen.recipe.dto.NutritionInfoDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeTemplateRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeTemplateResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** {@link StarterRecipeWriter}: from a dish to a recipe with a running workflow, and what each failure means. */
class StarterRecipeWriterTest {

    private static final Long ADMIN = 7L;

    private final RecipeDraftWriter drafts = mock(RecipeDraftWriter.class);
    private final RecipeTemplateService recipes = mock(RecipeTemplateService.class);
    private final RecipeAiWorkflowService workflows = mock(RecipeAiWorkflowService.class);
    private final StarterRecipeRunStore store = mock(StarterRecipeRunStore.class);
    private final TaskPool pool = mock(TaskPool.class);
    private final StarterRecipeWriter writer = new StarterRecipeWriter(drafts, recipes, workflows, store, pool);

    private final StarterRecipeRun run = new StarterRecipeRun();
    private final Dish dish = new Dish("d1", "Avial", "Kerala", "Mixed vegetables in coconut");

    @BeforeEach
    void setUp() {
        when(pool.submit(any())).thenAnswer(invocation -> {
            invocation.getArgument(0, NamedTask.class).task().execute();
            return null;
        });
        run.setId("run");
        run.setStartedBy(ADMIN);
        run.setCountry("India");
        run.setWishes("vegetarian only");
        run.setDishes(List.of(dish));
        dish.moveTo(DishStatus.WRITING, Instant.now());
        when(drafts.write(any(), any(), any(), any())).thenReturn(new RecipeDraft("Kerala Avial", "A thick mixed curry.", 4, 40,
                List.of(new DraftIngredient("coconut", "100", "g", null)), List.of("Cook it."), List.of()));
        when(recipes.create(any())).thenReturn(RecipeTemplateResponseDTO.builder().id(70L).build());
        when(workflows.create(any(), any(), any())).thenReturn(RecipeAiWorkflowResponseDTO.builder().workflowId("wf").build());
    }

    @Test
    void aDishBecomesARecipeWithEveryPartSelected() {
        AtomicReference<String> bulkRun = new AtomicReference<>();
        when(workflows.create(any(), any(), any())).thenAnswer(invocation -> {
            bulkRun.set(BulkAiRun.current());
            return RecipeAiWorkflowResponseDTO.builder().workflowId("wf").build();
        });
        writer.submit(run, dish);

        ArgumentCaptor<String> request = ArgumentCaptor.forClass(String.class);
        verify(drafts).write(eq(ADMIN), request.capture(), contains("starter-d1-"), eq("d1"));
        assertThat(request.getValue()).contains("\"Avial\"", "Kerala, India", "vegetarian only");

        ArgumentCaptor<RecipeTemplateRequestDTO> recipe = ArgumentCaptor.forClass(RecipeTemplateRequestDTO.class);
        verify(recipes).create(recipe.capture());
        assertThat(recipe.getValue().getName()).isEqualTo("Avial");
        assertThat(recipe.getValue().getDescription()).isEqualTo("A thick mixed curry. From Kerala, India.");
        assertThat(recipe.getValue().getCreatedBy()).isEqualTo(ADMIN);
        assertThat(recipe.getValue().getClientRequestId()).isEqualTo("starter-d1");

        ArgumentCaptor<NutritionInfoDTO> servings = ArgumentCaptor.forClass(NutritionInfoDTO.class);
        verify(recipes).updateNutrition(eq(70L), eq(ADMIN), servings.capture());
        assertThat(servings.getValue().getServings()).isEqualTo(4);

        ArgumentCaptor<RecipeAiWorkflowCreateRequestDTO> workflow = ArgumentCaptor.forClass(RecipeAiWorkflowCreateRequestDTO.class);
        verify(workflows).create(eq(ADMIN), eq(70L), workflow.capture());
        assertThat(workflow.getValue().getRecipeText()).contains("coconut", "Cook it.");
        assertThat(bulkRun.get()).isEqualTo("run");

        assertThat(dish.getStatus()).isEqualTo(DishStatus.STEPS);
        assertThat(dish.getRecipeId()).isEqualTo(70L);
        assertThat(dish.getWorkflowId()).isEqualTo("wf");
        assertThat(dish.getStartedOn()).isEqualTo(StarterRecipeRunner.SERVER_ID);
        assertThat(writer.isWriting("d1")).isFalse();
    }

    @Test
    void aTextThatIsNoRecipeIsAskedForOnceMore() {
        when(drafts.write(any(), any(), any(), any())).thenThrow(new AssistantReplyException("AI didn't answer with a recipe."));
        writer.submit(run, dish);
        verify(drafts, times(2)).write(any(), any(), any(), any());
        verify(recipes, never()).create(any());
        assertThat(dish.getStatus()).isEqualTo(DishStatus.FAILED);
        assertThat(dish.isRetryable()).isTrue();
        assertThat(dish.getProblem()).isNotBlank();
    }

    @Test
    void aBusySystemPutsTheDishBackInTheQueue_forLongerEachTime() {
        when(drafts.write(any(), any(), any(), any())).thenThrow(mock(AiQueueFullException.class, invocation ->
                invocation.getMethod().getName().equals("getStatus") ? org.springframework.http.HttpStatus.TOO_MANY_REQUESTS : null));
        writer.submit(run, dish);
        assertThat(dish.getStatus()).isEqualTo(DishStatus.WAITING);
        assertThat(dish.isRetried()).isFalse();
        assertThat(dish.canStart(Instant.now())).isFalse();
        assertThat(dish.canStart(Instant.now().plusSeconds(31))).isTrue();

        dish.moveTo(DishStatus.WRITING, Instant.now());
        writer.submit(run, dish);
        assertThat(dish.canStart(Instant.now().plusSeconds(31))).isFalse();
        assertThat(dish.canStart(Instant.now().plusSeconds(61))).isTrue();
    }

    @Test
    void aSystemThatStaysBusyFailsTheDishInTheEnd() {
        dish.setPostponed(StarterRecipeWriter.MAX_POSTPONED);
        when(drafts.write(any(), any(), any(), any())).thenThrow(mock(AiQueueFullException.class, invocation ->
                invocation.getMethod().getName().equals("getStatus") ? org.springframework.http.HttpStatus.TOO_MANY_REQUESTS : null));
        writer.submit(run, dish);
        verify(drafts, times(1)).write(any(), any(), any(), any());
        assertThat(dish.getStatus()).isEqualTo(DishStatus.FAILED);
        assertThat(dish.isRetryable()).isTrue();
    }

    @Test
    void aFullPoolLeavesTheDishFree() {
        org.mockito.Mockito.doThrow(new java.util.concurrent.RejectedExecutionException("full")).when(pool).submit(any());
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> writer.submit(run, dish))).isNotNull();
        assertThat(writer.isWriting("d1")).isFalse();
    }
}
