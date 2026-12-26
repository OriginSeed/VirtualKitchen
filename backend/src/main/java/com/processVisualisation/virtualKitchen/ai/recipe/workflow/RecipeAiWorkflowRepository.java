package com.processVisualisation.virtualKitchen.ai.recipe.workflow;

import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiWorkflow;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RecipeAiWorkflowRepository extends MongoRepository<RecipeAiWorkflow, String> {

    /** The recipe's open workflow, if any (see {@link RecipeAiWorkflow#getActiveKey()}). */
    Optional<RecipeAiWorkflow> findByActiveKey(String activeKey);

    /** The open workflows of these recipes. */
    List<RecipeAiWorkflow> findByRecipeIdInAndActiveKeyNotNull(Collection<Long> recipeIds);

    /** The open workflows the user started themselves (not a bulk run's), newest first. */
    List<RecipeAiWorkflow> findTop10ByUserIdAndActiveKeyNotNullAndBulkRunIdIsNullOrderByCreatedAtDesc(Long userId);

    /** The user's newest workflow for the recipe that hasn't been dismissed, offered again when the recipe reopens. */
    Optional<RecipeAiWorkflow> findFirstByRecipeIdAndUserIdAndDismissedAtIsNullOrderByCreatedAtDesc(Long recipeId, Long userId);
}
