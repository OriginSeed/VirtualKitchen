package com.processVisualisation.virtualKitchen.ai.recipe.generation;

import com.processVisualisation.virtualKitchen.ai.recipe.RecipeProcessAiException;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.RecipeProcessGenerationJobService.ResultClaim;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationJobResponseDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationResultDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessBatchItemDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessType;
import com.processVisualisation.virtualKitchen.recipe.service.ProcessService;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** {@link GeneratedRecipeApplier}, with the real converter and the results of the shared conversion cases. */
class GeneratedRecipeApplierTest {

    private static final Long USER = 7L;
    private static final Long RECIPE = 70L;

    private final RecipeProcessGenerationJobService generationJobs = mock(RecipeProcessGenerationJobService.class);
    private final RecipeTemplateService recipes = mock(RecipeTemplateService.class);
    private final ProcessService processes = mock(ProcessService.class);
    private final GeneratedRecipeApplier applier = new GeneratedRecipeApplier(generationJobs,
            new GeneratedRecipeConverter(new RecipeStepVocabularyProvider()), recipes, processes);

    @BeforeEach
    void setUp() {
        claim(true, false);
        when(recipes.createMainProcess(RECIPE, USER)).thenReturn(process(1L, ProcessType.MAIN));
        when(processes.create(eq(RECIPE), eq(USER), any())).thenReturn(process(2L, ProcessType.SUBPROCESS));
    }

    @Test
    void savesTheStepsInOneGo_andOnlyThenMarksThemSaved() throws Exception {
        result(caseWith(true, false));
        assertThat(applier.apply(USER, RECIPE, "job", "me")).isTrue();

        assertThat(saved()).extracting(ProcessBatchItemDTO::getProcessId).containsExactly(1L, 2L);
        assertThat(saved()).allSatisfy(item -> assertThat(item.getNodes()).isNotEmpty());
        InOrder order = inOrder(processes, generationJobs);
        order.verify(processes).updateAll(eq(RECIPE), eq(USER), any(), isNull());
        order.verify(generationJobs).markResultApplied(USER, RECIPE, "job");
    }

    @Test
    void usesThePreparationThatIsThere() throws Exception {
        result(caseWith(true, false));
        when(processes.listByRecipe(RECIPE, USER)).thenReturn(List.of(process(1L, ProcessType.MAIN), process(9L, ProcessType.SUBPROCESS)));
        applier.apply(USER, RECIPE, "job", "me");
        assertThat(saved()).extracting(ProcessBatchItemDTO::getProcessId).containsExactly(1L, 9L);
        verify(processes, never()).create(any(), any(), any());
    }

    @Test
    void removesThePreparationOfAnEarlierAttempt() throws Exception {
        result(caseWith(false, false));
        when(processes.listByRecipe(RECIPE, USER)).thenReturn(List.of(process(9L, ProcessType.SUBPROCESS)));
        applier.apply(USER, RECIPE, "job", "me");
        assertThat(saved()).extracting(ProcessBatchItemDTO::getProcessId).containsExactly(1L);
        verify(processes).delete(RECIPE, 9L, USER);
    }

    @Test
    void savesNothingWhenTheStepsDontFitTogether() throws Exception {
        result(caseWith(null, true));
        assertThatThrownBy(() -> applier.apply(USER, RECIPE, "job", "me"))
                .isInstanceOf(RecipeProcessAiException.class).hasMessageContaining("don't fit together");
        verify(processes, never()).updateAll(any(), any(), any(), any());
        verify(generationJobs, never()).markResultApplied(any(), any(), any());
    }

    @Test
    void anEmptyResultIsRefused() {
        result(new RecipeProcessGenerationResultDTO());
        assertThatThrownBy(() -> applier.apply(USER, RECIPE, "job", "me")).hasMessageContaining("no steps");
    }

    @Test
    void leavesStepsAnotherPageSavedOrIsSaving() {
        claim(false, true);
        assertThat(applier.apply(USER, RECIPE, "job", "me")).isTrue();
        claim(false, false);
        assertThat(applier.apply(USER, RECIPE, "job", "me")).isFalse();
        verifyNoInteractions(processes, recipes);
    }

    // --- helpers -------------------------------------------------------------------------------

    private void claim(boolean claimed, boolean applied) {
        when(generationJobs.claimResult(USER, RECIPE, "job", "me")).thenReturn(new ResultClaim(claimed, applied));
    }

    private void result(RecipeProcessGenerationResultDTO result) {
        when(generationJobs.getJobStatus(USER, RECIPE, "job"))
                .thenReturn(RecipeProcessGenerationJobResponseDTO.builder().result(result).build());
    }

    private List<ProcessBatchItemDTO> saved() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ProcessBatchItemDTO>> items = ArgumentCaptor.forClass(List.class);
        verify(processes).updateAll(eq(RECIPE), eq(USER), items.capture(), isNull());
        return items.getValue();
    }

    private static ProcessResponseDTO process(Long id, ProcessType type) {
        return ProcessResponseDTO.builder().id(id).type(type).build();
    }

    /** The first shared case like this; {@code preparations} null: either. */
    private static RecipeProcessGenerationResultDTO caseWith(Boolean preparations, boolean problems) throws Exception {
        ObjectMapper json = new ObjectMapper();
        try (InputStream file = GeneratedRecipeApplierTest.class.getResourceAsStream("/generation/generated-recipe-cases.json")) {
            for (JsonNode testCase : json.readTree(file)) {
                RecipeProcessGenerationResultDTO result = json.treeToValue(testCase.path("result"), RecipeProcessGenerationResultDTO.class);
                if ((testCase.path("expected").path("problems").size() > 0) == problems
                        && (preparations == null || GeneratedRecipeConverter.hasPreparations(result) == preparations)) return result;
            }
        }
        throw new IllegalStateException("No such shared case");
    }
}
