package com.processVisualisation.virtualKitchen.recipe.service;

import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeIngredient;

import java.util.ArrayList;
import java.util.List;

/** Deep copies of a recipe's embedded data, shared by "Add to My Recipes" and new recipe versions. */
final class RecipeContentCopies {

    private RecipeContentCopies() {
    }

    static List<RecipeIngredient> cloneIngredients(List<RecipeIngredient> ingredients) {
        List<RecipeIngredient> result = new ArrayList<>();
        if (ingredients == null) {
            return result;
        }

        for (RecipeIngredient ingredient : ingredients) {
            RecipeIngredient copy = new RecipeIngredient();
            copy.setIngredientId(ingredient.getIngredientId());
            copy.setQuantity(ingredient.getQuantity());
            copy.setUnit(ingredient.getUnit());
            copy.setNotes(ingredient.getNotes());
            copy.setPreparation(ingredient.getPreparation());
            result.add(copy);
        }

        return result;
    }

    static NutritionInfo cloneNutrition(NutritionInfo nutrition) {
        if (nutrition == null) {
            return null;
        }

        NutritionInfo copy = new NutritionInfo();
        copy.setCalories(nutrition.getCalories());
        copy.setProteinGrams(nutrition.getProteinGrams());
        copy.setCarbohydratesGrams(nutrition.getCarbohydratesGrams());
        copy.setFatGrams(nutrition.getFatGrams());
        copy.setFiberGrams(nutrition.getFiberGrams());
        copy.setSodiumMilligrams(nutrition.getSodiumMilligrams());
        copy.setServings(nutrition.getServings());
        return copy;
    }
}
