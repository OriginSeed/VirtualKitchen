package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeThumbnailDTO;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessType;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeIngredient;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeThumbnailService;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import com.processVisualisation.virtualKitchen.store.units.UnitType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A shared recipe reads like one: amounts as recipes write them, and each ingredient listed once. */
class PublicRecipeServiceTest {

    private final RecipeStepVocabularyProvider vocabulary = new RecipeStepVocabularyProvider();
    private final IngredientRepository ingredients = mock(IngredientRepository.class);
    private final ProcessRepository processes = mock(ProcessRepository.class);
    private final RecipeTemplate recipe = new RecipeTemplate();
    private PublicRecipeService service;

    @BeforeEach
    void setUp() {
        recipe.setId(5L);
        recipe.setName("Soup");
        RecipeShareService shares = mock(RecipeShareService.class);
        when(shares.resolve("tok")).thenReturn(recipe);
        when(shares.toDto("tok")).thenReturn(new ShareLinkDTO("tok", "http://share/tok", "http://app/tok"));
        RecipeThumbnailService thumbnails = mock(RecipeThumbnailService.class);
        when(thumbnails.resolveAll(List.of(5L))).thenReturn(Map.of(5L, RecipeThumbnailDTO.builder().recipeId(5L).build()));
        when(thumbnails.stepImageUrls(any())).thenReturn(Map.of());
        service = new PublicRecipeService(shares, processes, thumbnails, ingredients, mock(UserRepository.class), vocabulary);
    }

    private static Map<String, Object> use(String ingredientId, Double quantity, String unit) {
        Map<String, Object> use = new LinkedHashMap<>();
        use.put("ingredientId", ingredientId);
        use.put("quantity", quantity);
        use.put("unit", unit);
        return use;
    }

    private static Map<String, Object> with(Map<String, Object> use, String key, String value) {
        use.put(key, value);
        return use;
    }

    @SafeVarargs
    private static Process.ProcessNode step(String id, String minutes, Map<String, Object>... uses) {
        Process.ProcessNode node = new Process.ProcessNode();
        node.setId(id);
        node.setKind(ProcessNodeKind.STEP);
        node.setData(Map.of("step", Map.of("action", "saute", "durationValue", minutes, "durationUnit", "minutes",
                "actionOn", Map.of("ingredients", List.of(uses)))));
        return node;
    }

    private static Process process(long id, ProcessType type, Process.ProcessNode... nodes) {
        Process process = new Process();
        process.setId(id);
        process.setType(type);
        process.setNodes(new ArrayList<>(List.of(nodes)));
        return process;
    }

    @Test
    void stepsSayTheirAmountsTheWayRecipesDo() {
        when(processes.findByRecipeId(5L)).thenReturn(List.of(process(1, ProcessType.MAIN,
                step("a", "1", use("dried-oregano", 0.5, "tsp"), use("onion", 2.0, "piece"), use("curry-leaves", 8.0, "leaf"),
                        use("salt", null, "to-taste"), use("vegetable-stock", 1.5, "cup"), use("vegetable-stock", 250.0, "ml"),
                        with(use("custom", 2.0, "custom"), "customIngredientName", "Mum's stock mix")))));

        PublicRecipeDTO.Step step = service.get("tok").steps().get(0);

        assertThat(step.duration()).isEqualTo("1 minute");
        assertThat(step.ingredients()).containsExactly("½ tsp Dried Oregano", "2 Onions", "8 Curry Leaves", "Salt, to taste",
                "1½ cups Vegetable Stock", "250 ml Vegetable Stock", "2 Mum's stock mix");
    }

    @Test
    void theIngredientListAddsUpWhatTheStepsUse() {
        when(processes.findByRecipeId(5L)).thenReturn(List.of(
                process(1, ProcessType.MAIN,
                        step("a", "5", use("olive-oil", 1.0, "tbsp"), use("salt", 0.5, "tsp")),
                        step("b", "5", use("salt", 0.25, "tsp"), use("olive-oil", 1.0, "tsp"), use("salt", null, "to-taste"))),
                process(2, ProcessType.SUBPROCESS,
                        step("c", "2", with(use("onion", 1.0, "piece"), "preparationStyleId", "finely-chopped")),
                        step("d", "2", with(use("onion", 1.0, "piece"), "preparationStyleId", "finely-chopped")))));

        // Preparation comes first, as when cooking.
        assertThat(service.get("tok").ingredients()).containsExactly(
                new PublicRecipeDTO.Ingredient("Onions", "2", "finely chopped"),
                new PublicRecipeDTO.Ingredient("Olive Oil", "1 tbsp + 1 tsp", null),
                new PublicRecipeDTO.Ingredient("Salt", "¾ tsp", "plus more to taste"));
    }

    @Test
    void theAuthorsOwnIngredientListComesFirst() {
        RecipeIngredient flour = new RecipeIngredient();
        flour.setIngredientId(9L);
        flour.setQuantity(1.5);
        flour.setUnit(UnitType.KG);
        flour.setPreparation("sifted");
        recipe.setIngredients(List.of(flour));
        Ingredient known = new Ingredient();
        known.setId(9L);
        known.setName("Flour");
        when(ingredients.findAllById(List.of(9L))).thenReturn(List.of(known));
        when(processes.findByRecipeId(5L)).thenReturn(List.of(process(1, ProcessType.MAIN, step("a", "5", use("salt", 1.0, "tsp")))));

        assertThat(service.get("tok").ingredients())
                .containsExactly(new PublicRecipeDTO.Ingredient("Flour", "1.5 kg", "sifted"));
    }

    @Test
    void amountsMatchTheAppsOwnWording() {
        assertThat(List.of(0.125, 0.33, 0.67, 1.5, 0.4, 3.0).stream().map(amount -> KitchenAmounts.format(amount, null)))
                .containsExactly("⅛", "⅓", "⅔", "1½", "0.4", "3");
        // A third stored as 0.33, three times over.
        assertThat(KitchenAmounts.format(0.99, unit("cup"))).isEqualTo("1 cup");
        assertThat(KitchenAmounts.format(2, unit("leaf"))).isEqualTo("2 leaves");
        assertThat(KitchenAmounts.format(3, unit("tbsp"))).isEqualTo("3 tbsp");
        assertThat(KitchenAmounts.format(0.05, unit("tsp"))).isEqualTo("1 pinch");
        assertThat(KitchenAmounts.format(0.004, unit("g"))).isEqualTo("0.004 g");
        assertThat(List.of("Tomato", "Green Chili", "Bay Leaf", "Curry Leaves", "Berry").stream().map(KitchenAmounts::plural))
                .containsExactly("Tomatoes", "Green Chilies", "Bay Leaves", "Curry Leaves", "Berries");
    }

    private RecipeStepVocabularyProvider.UnitDefinition unit(String id) {
        return vocabulary.unit(id).orElseThrow();
    }
}
