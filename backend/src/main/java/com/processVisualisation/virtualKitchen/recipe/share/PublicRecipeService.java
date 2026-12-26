package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider;
import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider.UnitDefinition;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessType;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeIngredient;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.StepAnnotations;
import com.processVisualisation.virtualKitchen.recipe.nutrition.EffectiveNutrition;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.service.ProcessStepOrder;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeThumbnailService;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Builds the read-only {@link PublicRecipeDTO} a share link opens. The recipe's structured steps (action ids,
 * catalog ingredient ids, annotated instructions) are turned into plain, display-ready text here, so the public
 * page needs no catalog or vocabulary of its own.
 */
@Service
public class PublicRecipeService {

    private final RecipeShareService shareService;
    private final ProcessRepository processRepository;
    private final RecipeThumbnailService thumbnailService;
    private final IngredientRepository ingredientRepository;
    private final UserRepository userRepository;
    private final RecipeStepVocabularyProvider vocabulary;

    public PublicRecipeService(RecipeShareService shareService, ProcessRepository processRepository,
                               RecipeThumbnailService thumbnailService, IngredientRepository ingredientRepository,
                               UserRepository userRepository, RecipeStepVocabularyProvider vocabulary) {
        this.shareService = shareService;
        this.processRepository = processRepository;
        this.thumbnailService = thumbnailService;
        this.ingredientRepository = ingredientRepository;
        this.userRepository = userRepository;
        this.vocabulary = vocabulary;
    }

    /**
     * The public view of the recipe a share token opens.
     *
     * @throws java.util.NoSuchElementException when the link doesn't open a public recipe
     */
    public PublicRecipeDTO get(String token) {
        RecipeTemplate recipe = shareService.resolve(token);
        ShareLinkDTO link = shareService.toDto(token);

        List<Process> processes = processRepository.findByRecipeId(recipe.getId());
        List<PublicRecipeDTO.Step> steps = new ArrayList<>();
        List<PublicRecipeDTO.Step> preparation = new ArrayList<>();
        // Every use of an ingredient, in the order the recipe is cooked.
        List<IngredientUse> uses = new ArrayList<>();
        processes.stream()
                .filter(process -> process.getType() == ProcessType.SUBPROCESS)
                .sorted(Comparator.comparing(Process::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(sub -> preparation.addAll(stepsOf(sub, uses)));
        renumber(preparation);
        processes.stream()
                .filter(process -> process.getType() == ProcessType.MAIN)
                .findFirst()
                .ifPresent(main -> steps.addAll(stepsOf(main, uses)));

        String imageUrl = thumbnailService.resolveAll(List.of(recipe.getId())).get(recipe.getId()).getThumbnailUrl();

        return new PublicRecipeDTO(
                token,
                link.shareUrl(),
                recipe.getName(),
                recipe.getDescription(),
                StringUtils.hasText(imageUrl) ? imageUrl : null,
                authorName(recipe.getCreatedBy()),
                ingredientsOf(recipe, uses),
                preparation,
                steps,
                nutritionOf(recipe));
    }

    /** The process's steps, in order; what they use is added to {@code uses}. */
    private List<PublicRecipeDTO.Step> stepsOf(Process process, List<IngredientUse> uses) {
        Map<String, String> images = thumbnailService.stepImageUrls(process);
        List<PublicRecipeDTO.Step> steps = new ArrayList<>();
        int number = 1;
        for (Process.ProcessNode node : ProcessStepOrder.orderedSteps(process)) {
            Map<?, ?> fields = fieldsOf(node.getData());
            String actionId = text(fields.get("action"));
            String action = "custom".equals(actionId) ? text(fields.get("customActionName"))
                    : StringUtils.hasText(actionId) ? vocabulary.actionLabel(actionId) : "";
            String description = text(fields.get("actionDescription"));
            String instruction = description.isEmpty() ? "" : StepAnnotations.toPlainText(description).trim();
            String durationValue = text(fields.get("durationValue"));
            String durationUnit = text(fields.get("durationUnit"));
            // The unit is stored in the plural: "1 minutes".
            String duration = durationValue.isEmpty() || durationUnit.isEmpty() ? null
                    : durationValue + " " + (durationValue.equals("1") ? durationUnit.replaceFirst("s$", "") : durationUnit);
            if (action.isEmpty() && instruction.isEmpty()) {
                continue;
            }
            List<IngredientUse> stepUses = usesOf(fields);
            uses.addAll(stepUses);
            steps.add(new PublicRecipeDTO.Step(number++, action, instruction,
                    stepUses.stream().map(IngredientUse::line).toList(), duration, images.get(node.getId())));
        }
        return steps;
    }

    private List<IngredientUse> usesOf(Map<?, ?> fields) {
        if (!(fields.get("actionOn") instanceof Map<?, ?> actionOn) || !(actionOn.get("ingredients") instanceof List<?> raw)) {
            return List.of();
        }
        List<IngredientUse> uses = new ArrayList<>();
        for (Object entry : raw) {
            if (!(entry instanceof Map<?, ?> ingredient)) continue;
            String ingredientId = text(ingredient.get("ingredientId"));
            if (ingredientId.isEmpty()) continue;
            String custom = text(ingredient.get("customIngredientName"));
            boolean isCustom = "custom".equals(ingredientId) && !custom.isEmpty();
            String unitId = text(ingredient.get("unit"));
            String style = text(ingredient.get("preparationStyleId"));
            String name = isCustom ? custom : vocabulary.ingredientLabel(ingredientId);
            uses.add(new IngredientUse(
                    isCustom ? "custom:" + custom.toLowerCase(Locale.ROOT) : ingredientId,
                    name,
                    isCustom ? name : several(name),
                    ingredient.get("quantity") instanceof Number number ? number.doubleValue() : null,
                    unitOf(unitId),
                    "custom".equals(unitId) ? text(ingredient.get("customUnit")) : "",
                    "custom".equals(style) ? text(ingredient.get("customPreparationStyle"))
                            : style.isEmpty() ? "" : vocabulary.preparationStyleLabel(style).split(" / ")[0].toLowerCase(Locale.ROOT)));
        }
        return uses;
    }

    /** "Onions" for "Onion"; a name with brackets or a second name in it stays as it is. */
    private static String several(String name) {
        return name.matches("[\\p{L} ]+") ? KitchenAmounts.plural(name) : name;
    }

    /** The catalog unit; null for a plain count ("piece"), a custom unit or none. */
    private UnitDefinition unitOf(String idOrLegacy) {
        return vocabulary.resolveUnitId(idOrLegacy)
                .filter(id -> !"piece".equals(id) && !"custom".equals(id))
                .flatMap(vocabulary::unit)
                .orElse(null);
    }

    /** The recipe's own ingredient list, or, when the author kept ingredients only on the steps, what those add up to. */
    private List<PublicRecipeDTO.Ingredient> ingredientsOf(RecipeTemplate recipe, List<IngredientUse> uses) {
        List<RecipeIngredient> own = recipe.getIngredients() == null ? List.of() : recipe.getIngredients();
        if (!own.isEmpty()) {
            List<Long> ids = own.stream().map(RecipeIngredient::getIngredientId).filter(Objects::nonNull).distinct().toList();
            Map<Long, String> names = ingredientRepository.findAllById(ids).stream()
                    .collect(Collectors.toMap(Ingredient::getId, Ingredient::getName, (a, b) -> a));
            return own.stream()
                    .filter(line -> names.containsKey(line.getIngredientId()))
                    .map(line -> {
                        String name = names.get(line.getIngredientId());
                        return new IngredientUse(name, name, several(name), line.getQuantity(),
                                line.getUnit() == null ? null : unitOf(line.getUnit().name()), "", text(line.getPreparation()))
                                .toIngredient();
                    })
                    .toList();
        }
        return IngredientUse.totals(uses);
    }

    private static PublicRecipeDTO.Nutrition nutritionOf(RecipeTemplate recipe) {
        NutritionInfo info = EffectiveNutrition.of(recipe);
        if (info == null || info.getCalories() == null) {
            return null;
        }
        return new PublicRecipeDTO.Nutrition(info.getCalories(), info.getProteinGrams(), info.getCarbohydratesGrams(),
                info.getFatGrams(), info.getFiberGrams(), info.getSodiumMilligrams(), info.getServings());
    }

    /** First name only: a public page shouldn't show a full name. */
    private String authorName(Long userId) {
        if (userId == null) return null;
        return userRepository.findById(userId)
                .map(user -> user.getName() == null ? "" : user.getName().trim())
                .filter(name -> !name.isEmpty())
                .map(name -> name.split("\\s+")[0])
                .orElse(null);
    }

    private static void renumber(List<PublicRecipeDTO.Step> steps) {
        for (int i = 0; i < steps.size(); i++) {
            PublicRecipeDTO.Step step = steps.get(i);
            steps.set(i, new PublicRecipeDTO.Step(i + 1, step.action(), step.instruction(), step.ingredients(),
                    step.duration(), step.imageUrl()));
        }
    }

    private static Map<?, ?> fieldsOf(Map<String, Object> data) {
        if (data == null) return Map.of();
        return data.get("step") instanceof Map<?, ?> step ? step : data;
    }

    private static String text(Object value) {
        return value instanceof String string ? string.trim() : value instanceof Number number ? number.toString() : "";
    }
}
