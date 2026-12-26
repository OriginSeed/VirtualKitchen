package com.processVisualisation.virtualKitchen.ai.assistant.context;

import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecipeCatalogDigestServiceTest {

    @Test
    void digest_listsOwnAndPublicRecipesWithIngredients() {
        RecipeTemplateRepository recipes = mock(RecipeTemplateRepository.class);
        ProcessRepository processes = mock(ProcessRepository.class);
        IngredientRepository ingredients = mock(IngredientRepository.class);
        RecipeTemplate mine = recipe(1L, "Paneer tikka", 7L, 400d, 30d);
        RecipeTemplate theirs = recipe(2L, "Veg soup", 8L, 150d, 5d);
        theirs.setVisibility(Visibility.PUBLIC);
        when(recipes.findPrimaryByCreatedBy(7L)).thenReturn(List.of(mine));
        when(recipes.findPrimaryByVisibilityAndCreatedByNot(Visibility.PUBLIC, 7L)).thenReturn(List.of(theirs));
        when(processes.findByRecipeIdIn(anyCollection())).thenReturn(List.of(process(1L, "11", "11", "custom")));
        Ingredient paneer = new Ingredient();
        paneer.setId(11L);
        paneer.setName("Paneer");
        when(ingredients.findAllById(any())).thenReturn(List.of(paneer));

        RecipeCatalogDigestService.Digest digest = new RecipeCatalogDigestService(recipes, processes, ingredients)
                .digest(7L, "protein");

        assertThat(digest.total()).isEqualTo(2);
        assertThat(digest.candidates()).containsKeys(1L, 2L);
        assertThat(digest.text()).contains("#1 | Paneer tikka | mine | 400 kcal, protein 30 g per serving | ingredients: Paneer, Saffron | 3 steps")
                .contains("#2 | Veg soup | public");
    }

    @Test
    void line_saysWhenTheNutritionIsForTheWholeRecipe() {
        NutritionInfo nutrition = new NutritionInfo();
        nutrition.setCalories(1800d);

        assertThat(RecipeCatalogDigestService.line(new RecipeCatalogDigestService.Candidate(
                1L, "Veg curry", true, null, nutrition, true, List.of("Rice"), 1)))
                .isEqualTo("#1 | Veg curry | mine | 1800 kcal for the whole recipe | ingredients: Rice | 1 step");
        assertThat(RecipeCatalogDigestService.line(new RecipeCatalogDigestService.Candidate(
                1L, "Veg curry", true, null, null, false, List.of("Rice"), 2)))
                .isEqualTo("#1 | Veg curry | mine | nutrition unknown | ingredients: Rice | 2 steps");
    }

    @Test
    void best_prefersWordMatchesThenTheNutrientAsked() {
        List<RecipeTemplate> many = new ArrayList<>();
        IntStream.range(0, RecipeCatalogDigestService.MAX_RECIPES + 10)
                .forEach(i -> many.add(recipe((long) i + 100, "Plain dish " + i, 7L, 500d, (double) (i % 7))));
        RecipeTemplate chicken = recipe(1L, "Chicken curry", 8L, 500d, 1d);
        RecipeTemplate lean = recipe(2L, "Plain lentils", 8L, 300d, 25d);
        many.add(chicken);
        many.add(lean);

        List<RecipeTemplate> best = RecipeCatalogDigestService.best(many, "high protein chicken", 7L);

        assertThat(best).hasSize(RecipeCatalogDigestService.MAX_RECIPES);
        assertThat(best.get(0)).isSameAs(chicken);
        assertThat(best.get(1)).isSameAs(lean);
    }

    private static RecipeTemplate recipe(Long id, String name, Long owner, Double kcal, Double protein) {
        RecipeTemplate r = new RecipeTemplate();
        r.setId(id);
        r.setName(name);
        r.setCreatedBy(owner);
        NutritionInfo n = new NutritionInfo();
        n.setCalories(kcal);
        n.setProteinGrams(protein);
        r.setNutrition(n);
        return r;
    }

    private static Process process(Long recipeId, String... ingredientRefs) {
        Process p = new Process();
        p.setId(recipeId * 10);
        p.setRecipeId(recipeId);
        List<Process.ProcessNode> nodes = new ArrayList<>();
        for (String ref : ingredientRefs) {
            Process.ProcessNode node = new Process.ProcessNode();
            node.setId("n" + nodes.size());
            node.setKind(ProcessNodeKind.STEP);
            Map<String, Object> line = "custom".equals(ref)
                    ? Map.of("ingredientId", "custom", "customIngredientName", "Saffron")
                    : Map.of("ingredientId", ref);
            node.setData(Map.of("step", Map.of("actionOn", Map.of("ingredients", List.of(line)))));
            nodes.add(node);
        }
        p.setNodes(nodes);
        return p;
    }
}
