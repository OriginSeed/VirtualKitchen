package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider;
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
import com.processVisualisation.virtualKitchen.store.units.UnitType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
        processes.stream()
                .filter(process -> process.getType() == ProcessType.MAIN)
                .findFirst()
                .ifPresent(main -> steps.addAll(stepsOf(main)));
        processes.stream()
                .filter(process -> process.getType() == ProcessType.SUBPROCESS)
                .sorted(Comparator.comparing(Process::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(sub -> preparation.addAll(stepsOf(sub)));
        renumber(preparation);

        String imageUrl = thumbnailService.resolveAll(List.of(recipe.getId())).get(recipe.getId()).getThumbnailUrl();

        return new PublicRecipeDTO(
                token,
                link.shareUrl(),
                recipe.getName(),
                recipe.getDescription(),
                StringUtils.hasText(imageUrl) ? imageUrl : null,
                authorName(recipe.getCreatedBy()),
                ingredientsOf(recipe, preparation, steps),
                preparation,
                steps,
                nutritionOf(recipe));
    }

    private List<PublicRecipeDTO.Step> stepsOf(Process process) {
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
            String duration = !durationValue.isEmpty() && !durationUnit.isEmpty() ? durationValue + " " + durationUnit : null;
            if (action.isEmpty() && instruction.isEmpty()) {
                continue;
            }
            steps.add(new PublicRecipeDTO.Step(number++, action, instruction, stepIngredients(fields), duration,
                    images.get(node.getId())));
        }
        return steps;
    }

    private List<String> stepIngredients(Map<?, ?> fields) {
        if (!(fields.get("actionOn") instanceof Map<?, ?> actionOn) || !(actionOn.get("ingredients") instanceof List<?> raw)) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (Object entry : raw) {
            if (!(entry instanceof Map<?, ?> ingredient)) continue;
            String ingredientId = text(ingredient.get("ingredientId"));
            if (ingredientId.isEmpty()) continue;
            String custom = text(ingredient.get("customIngredientName"));
            String name = "custom".equals(ingredientId) && !custom.isEmpty() ? custom : vocabulary.ingredientLabel(ingredientId);
            String unitId = text(ingredient.get("unit"));
            String customUnit = text(ingredient.get("customUnit"));
            String unit = "custom".equals(unitId) && !customUnit.isEmpty() ? customUnit : vocabulary.unitLabel(unitId);
            String amount = joinNonBlank(" ", quantity(ingredient.get("quantity")), unit);
            lines.add(joinNonBlank(" ", amount, name));
        }
        return lines;
    }

    /**
     * The recipe's own ingredient list, or, when the author kept ingredients only on the steps, every distinct
     * ingredient line the steps use.
     */
    private List<PublicRecipeDTO.Ingredient> ingredientsOf(RecipeTemplate recipe, List<PublicRecipeDTO.Step> preparation,
                                                         List<PublicRecipeDTO.Step> steps) {
        List<RecipeIngredient> own = recipe.getIngredients() == null ? List.of() : recipe.getIngredients();
        if (!own.isEmpty()) {
            List<Long> ids = own.stream().map(RecipeIngredient::getIngredientId).filter(Objects::nonNull).distinct().toList();
            Map<Long, String> names = ingredientRepository.findAllById(ids).stream()
                    .collect(Collectors.toMap(Ingredient::getId, Ingredient::getName, (a, b) -> a));
            return own.stream()
                    .filter(line -> names.containsKey(line.getIngredientId()))
                    .map(line -> new PublicRecipeDTO.Ingredient(names.get(line.getIngredientId()),
                            joinNonBlank(" ", quantity(line.getQuantity()), unitLabel(line.getUnit())),
                            StringUtils.hasText(line.getPreparation()) ? line.getPreparation().trim() : null))
                    .toList();
        }
        Set<String> lines = new LinkedHashSet<>();
        preparation.forEach(step -> lines.addAll(step.ingredients()));
        steps.forEach(step -> lines.addAll(step.ingredients()));
        return lines.stream().map(line -> new PublicRecipeDTO.Ingredient(line, null, null)).toList();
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

    private static String unitLabel(UnitType unit) {
        if (unit == null) return "";
        return switch (unit) {
            case KG -> "kg";
            case GRAM -> "g";
            case LITER -> "L";
            case ML -> "ml";
            case COUNT -> "";
        };
    }

    static String quantity(Object value) {
        if (!(value instanceof Number number)) return "";
        double amount = number.doubleValue();
        if (amount <= 0 || Double.isNaN(amount) || Double.isInfinite(amount)) return "";
        if (amount == Math.floor(amount)) return String.valueOf((long) amount);
        return String.valueOf(Math.round(amount * 100) / 100.0);
    }

    private static String text(Object value) {
        return value instanceof String string ? string.trim() : value instanceof Number number ? number.toString() : "";
    }

    private static String joinNonBlank(String separator, String... parts) {
        List<String> kept = new ArrayList<>();
        for (String part : parts) {
            if (part != null && !part.isBlank()) kept.add(part.trim());
        }
        return String.join(separator, kept);
    }
}
