package com.processVisualisation.virtualKitchen.ai.recipe.generation;

import com.processVisualisation.virtualKitchen.ai.recipe.RecipeProcessAiException;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.GeneratedRecipeConverter.Converted;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.GeneratedRecipeConverter.Flow;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationResultDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessBatchItemDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessType;
import com.processVisualisation.virtualKitchen.recipe.service.ProcessService;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Saves a finished generation as the recipe's steps on the server, for recipes nobody has open (starter recipes). For
 * a recipe that is open, the page does this itself (useGeneratedProcessApplier.ts); the same claim keeps the two from
 * writing one result over each other.
 */
@Service
public class GeneratedRecipeApplier {

    static final String PREPARATION_NAME = "Preparation";

    private static final Logger log = LoggerFactory.getLogger(GeneratedRecipeApplier.class);

    private final RecipeProcessGenerationJobService generationJobs;
    private final GeneratedRecipeConverter converter;
    private final RecipeTemplateService recipes;
    private final ProcessService processes;

    public GeneratedRecipeApplier(RecipeProcessGenerationJobService generationJobs, GeneratedRecipeConverter converter,
                                  RecipeTemplateService recipes, ProcessService processes) {
        this.generationJobs = generationJobs;
        this.converter = converter;
        this.recipes = recipes;
        this.processes = processes;
    }

    /**
     * Saves the job's result as the recipe's steps, once. Safe to call again after an interruption: until the result
     * is marked as applied, the same steps are written over the unfinished ones.
     *
     * @param claimant names who is saving, as an open page does with its page id
     * @return true when the steps are part of the saved recipe; false when an open page is just loading them
     * @throws RecipeProcessAiException when the result can't be saved as a recipe
     */
    public boolean apply(Long userId, Long recipeId, String jobId, String claimant) {
        RecipeProcessGenerationJobService.ResultClaim claim = generationJobs.claimResult(userId, recipeId, jobId, claimant);
        if (!claim.claimed()) return claim.applied();

        RecipeProcessGenerationResultDTO result = generationJobs.getJobStatus(userId, recipeId, jobId).getResult();
        if (result == null || result.getMainProcess() == null) {
            throw new RecipeProcessAiException("AI wrote no steps for this recipe.");
        }

        Long mainId = recipes.createMainProcess(recipeId, userId).getId();
        Optional<Long> oldPreparation = processes.listByRecipe(recipeId, userId).stream()
                .filter(process -> process.getType() == ProcessType.SUBPROCESS)
                .map(ProcessResponseDTO::getId)
                .findFirst();
        Long preparationId = !GeneratedRecipeConverter.hasPreparations(result) ? null
                : oldPreparation.orElseGet(() -> createPreparation(recipeId, userId));
        Converted converted = converter.convert(result, preparationId == null ? 0 : preparationId);
        if (!converted.problems().isEmpty()) {
            // Dropping the references would look like a success while losing what a step works on.
            log.warn("event=generated_recipe_inconsistent recipeId={} jobId={} problems={}", recipeId, jobId, converted.problems());
            throw new RecipeProcessAiException("The steps AI wrote don't fit together: " + converted.problems().get(0));
        }

        List<ProcessBatchItemDTO> items = new ArrayList<>();
        items.add(item(mainId, converted.mainName(), converted.main()));
        if (converted.preparation() != null) items.add(item(preparationId, PREPARATION_NAME, converted.preparation()));
        processes.updateAll(recipeId, userId, items, null);
        // The new steps are the whole recipe: a Preparation of an earlier attempt goes when they have none.
        if (preparationId == null) oldPreparation.ifPresent(id -> processes.delete(recipeId, id, userId));
        generationJobs.markResultApplied(userId, recipeId, jobId);
        log.info("event=generated_recipe_saved recipeId={} jobId={} steps={}", recipeId, jobId, converted.main().nodes().size());
        return true;
    }

    private Long createPreparation(Long recipeId, Long userId) {
        ProcessRequestDTO request = new ProcessRequestDTO();
        request.setType(ProcessType.SUBPROCESS);
        request.setName(PREPARATION_NAME);
        return processes.create(recipeId, userId, request).getId();
    }

    private static ProcessBatchItemDTO item(Long processId, String name, Flow flow) {
        ProcessBatchItemDTO item = new ProcessBatchItemDTO();
        item.setProcessId(processId);
        item.setName(name);
        item.setNodes(flow.nodes());
        item.setEdges(flow.edges());
        return item;
    }
}
