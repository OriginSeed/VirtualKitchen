package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.RecipeProcessGenerationJobService;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationJobResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationResultDTO;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.validation.RecipeReadinessEvaluator;
import com.processVisualisation.virtualKitchen.recipe.validation.RecipeReadinessEvaluator.Issue;
import com.processVisualisation.virtualKitchen.recipe.validation.RecipeReadinessEvaluator.Readiness;
import com.processVisualisation.virtualKitchen.recipe.validation.RecipeReadinessEvaluator.Severity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** {@link StarterRecipeChecks}: each thing that keeps a finished recipe private. */
class StarterRecipeChecksTest {

    private static final Long ADMIN = 7L;
    private static final Long RECIPE = 70L;

    private final ProcessRepository processes = mock(ProcessRepository.class);
    private final RecipeReadinessEvaluator readiness = mock(RecipeReadinessEvaluator.class);
    private final RecipeProcessGenerationJobService generationJobs = mock(RecipeProcessGenerationJobService.class);
    private final PublicRecipeNames publicNames = mock(PublicRecipeNames.class);
    private final StarterRecipeChecks checks = new StarterRecipeChecks(processes, readiness, generationJobs, publicNames);

    private final RecipeProcessGenerationResultDTO result = new RecipeProcessGenerationResultDTO();
    private final Dish dish = new Dish("d1", "Avial", "Kerala", null);

    @BeforeEach
    void aRecipeThatPasses() {
        dish.setRecipeId(RECIPE);
        savedStep(Map.of("step", Map.of("actionOn", Map.of("ingredients", List.of(Map.of("name", "coconut"))))));
        when(readiness.evaluate(any())).thenReturn(new Readiness(List.of()));
        when(generationJobs.getJobStatus(ADMIN, RECIPE, "job"))
                .thenReturn(RecipeProcessGenerationJobResponseDTO.builder().result(result).build());
    }

    @Test
    void aCompleteRecipeMayGoPublic() {
        assertThat(checks.publishProblem(ADMIN, dish, "job")).isNull();
        assertThat(checks.stepsProblem(RECIPE)).isNull();
    }

    @Test
    void notWhileAStepIsUnfinished() {
        when(readiness.evaluate(any())).thenReturn(new Readiness(List.of(
                new Issue("STEP_NO_ACTION", Severity.BLOCKER, 1L, "n2", "Step 2 has no action yet."))));
        assertThat(checks.publishProblem(ADMIN, dish, "job")).contains("Step 2 has no action yet.");
        assertThat(checks.stepsProblem(RECIPE)).contains("Step 2 has no action yet.");
    }

    @Test
    void aMereHintDoesNotKeepItPrivate() {
        when(readiness.evaluate(any())).thenReturn(new Readiness(List.of(
                new Issue("PREP_OUTPUT_UNUSED", Severity.WARNING, 1L, null, "Chopped onion isn't used."))));
        assertThat(checks.publishProblem(ADMIN, dish, "job")).isNull();
    }

    @Test
    void notWithoutIngredients() {
        savedStep(Map.of("step", Map.of("actionOn", Map.of("ingredients", List.of()))));
        assertThat(checks.publishProblem(ADMIN, dish, "job")).isEqualTo("The recipe has no ingredients.");
        savedStep(Map.of());
        assertThat(checks.publishProblem(ADMIN, dish, "job")).isEqualTo("The recipe has no ingredients.");
    }

    @Test
    void notWhenTheStepsCameWithAWarning() {
        result.setWarnings(List.of("The recipe text mentions rice, but no step uses it."));
        assertThat(checks.publishProblem(ADMIN, dish, "job")).contains("mentions rice");
    }

    @Test
    void notWhenThereIsOneWithThisNameAlready() {
        when(publicNames.isTaken("Avial", RECIPE)).thenReturn(true);
        assertThat(checks.publishProblem(ADMIN, dish, "job")).contains("already a public recipe");
    }

    private void savedStep(Map<String, Object> data) {
        Process process = new Process();
        Process.ProcessNode node = new Process.ProcessNode();
        node.setData(data);
        process.setNodes(List.of(node));
        when(processes.findByRecipeId(RECIPE)).thenReturn(List.of(process));
    }
}
