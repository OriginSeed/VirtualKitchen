package com.processVisualisation.virtualKitchen.ai.assistant.context;

import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.Process;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessNodeKind;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.nutrition.EffectiveNutrition;
import com.processVisualisation.virtualKitchen.recipe.repository.ProcessRepository;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipeorder.service.RecipeRequirementCalculator;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * The recipes a general assistant question is answered from: every recipe the user can read (their own main
 * versions and other users' public ones), one compact line each with nutrition, main ingredients and size. When
 * there are more than {@link #MAX_RECIPES}, the ones that best match the question are kept: words in the name or
 * description first, then the nutrient the question is about (such as protein for "high-protein ideas").
 */
@Service
public class RecipeCatalogDigestService {

    static final int MAX_RECIPES = 120;
    static final int MAX_INGREDIENTS_PER_RECIPE = 12;

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "the", "and", "or", "for", "with", "me", "my", "i", "to", "of", "in", "on", "is", "are", "what",
            "which", "show", "tell", "give", "suggest", "recipe", "recipes", "some", "any", "can", "you", "that", "it",
            "dish", "dishes", "please", "good", "best", "ideas", "idea");

    private final RecipeTemplateRepository recipeRepository;
    private final ProcessRepository processRepository;
    private final IngredientRepository ingredientRepository;

    public RecipeCatalogDigestService(RecipeTemplateRepository recipeRepository, ProcessRepository processRepository,
                                      IngredientRepository ingredientRepository) {
        this.recipeRepository = recipeRepository;
        this.processRepository = processRepository;
        this.ingredientRepository = ingredientRepository;
    }

    /**
     * @param wholeRecipe the nutrition is for the whole recipe, because its servings aren't known
     * @param ingredients main ingredient names, most used first
     */
    public record Candidate(Long id, String name, boolean mine, String description, NutritionInfo nutrition,
                            boolean wholeRecipe, List<String> ingredients, int steps) {
    }

    /**
     * @param text       the prompt block, one line per recipe
     * @param candidates the recipes in {@link #text}, by id: the only ids a reply may link to
     * @param total      how many recipes the user can read, before trimming to {@link #MAX_RECIPES}
     */
    public record Digest(String text, Map<Long, Candidate> candidates, int total) {
    }

    public Digest digest(Long userId, String question) {
        List<RecipeTemplate> readable = new ArrayList<>(recipeRepository.findPrimaryByCreatedBy(userId));
        readable.addAll(recipeRepository.findPrimaryByVisibilityAndCreatedByNot(Visibility.PUBLIC, userId));
        int total = readable.size();
        List<RecipeTemplate> chosen = total <= MAX_RECIPES ? readable : best(readable, question, userId);

        Map<Long, Contents> contents = contentsOf(chosen);
        Map<Long, Candidate> candidates = new LinkedHashMap<>();
        StringBuilder text = new StringBuilder();
        for (RecipeTemplate recipe : chosen) {
            Contents steps = contents.get(recipe.getId());
            Candidate candidate = new Candidate(recipe.getId(), recipe.getName(), recipe.isOwnedBy(userId),
                    recipe.getDescription(), EffectiveNutrition.of(recipe), EffectiveNutrition.isWholeRecipe(recipe),
                    steps.ingredients(), steps.steps());
            candidates.put(candidate.id(), candidate);
            text.append(line(candidate)).append('\n');
        }
        return new Digest(text.toString().trim(), candidates, total);
    }

    /** What a digest line says about a recipe's steps, as of one saved version of them. */
    private record Contents(Long revision, Instant readAt, List<String> ingredients, int steps) {
    }

    /** Reading every recipe's steps is most of a digest's work, so it is done again only for a recipe that changed. */
    private final Map<Long, Contents> contentsByRecipe = new ConcurrentHashMap<>();
    /** An ingredient renamed in the catalog shows its new name after at most this long. */
    private static final Duration CONTENTS_MAX_AGE = Duration.ofMinutes(15);
    private static final int MAX_REMEMBERED = 2_000;

    private Map<Long, Contents> contentsOf(List<RecipeTemplate> recipes) {
        Instant now = Instant.now();
        Map<Long, Contents> result = new HashMap<>();
        List<RecipeTemplate> changed = new ArrayList<>();
        for (RecipeTemplate recipe : recipes) {
            Contents known = contentsByRecipe.get(recipe.getId());
            if (known != null && Objects.equals(known.revision(), recipe.getProcessRevision())
                    && known.readAt().plus(CONTENTS_MAX_AGE).isAfter(now)) {
                result.put(recipe.getId(), known);
            } else {
                changed.add(recipe);
            }
        }
        if (changed.isEmpty()) return result;

        Map<Long, List<Process>> processesByRecipe = processRepository
                .findByRecipeIdIn(changed.stream().map(RecipeTemplate::getId).toList()).stream()
                .collect(Collectors.groupingBy(Process::getRecipeId));
        Set<Long> ingredientIds = new HashSet<>();
        processesByRecipe.values().forEach(list -> ingredientIds.addAll(RecipeRequirementCalculator.referencedIngredientIds(list)));
        Map<Long, String> names = ingredientIds.isEmpty() ? Map.of()
                : ingredientRepository.findAllById(ingredientIds).stream()
                .collect(Collectors.toMap(Ingredient::getId, Ingredient::getName, (a, b) -> a));
        if (contentsByRecipe.size() > MAX_REMEMBERED) contentsByRecipe.clear();
        for (RecipeTemplate recipe : changed) {
            List<Process> processes = processesByRecipe.getOrDefault(recipe.getId(), List.of());
            Contents read = new Contents(recipe.getProcessRevision(), now, ingredientNames(processes, names), stepCount(processes));
            contentsByRecipe.put(recipe.getId(), read);
            result.put(recipe.getId(), read);
        }
        return result;
    }

    static String line(Candidate c) {
        StringBuilder line = new StringBuilder("#").append(c.id()).append(" | ").append(c.name())
                .append(" | ").append(c.mine() ? "mine" : "public");
        String nutrition = NutritionText.of(c.nutrition());
        line.append(" | ").append(nutrition == null ? "nutrition unknown"
                : nutrition + (c.wholeRecipe() ? " for the whole recipe" : " per serving"));
        if (!c.ingredients().isEmpty()) line.append(" | ingredients: ").append(String.join(", ", c.ingredients()));
        line.append(" | ").append(c.steps()).append(c.steps() == 1 ? " step" : " steps");
        if (StringUtils.hasText(c.description())) {
            String d = c.description().trim().replaceAll("\\s+", " ");
            line.append(" | ").append(d.length() > 140 ? d.substring(0, 140) + "…" : d);
        }
        return line.toString();
    }

    /** The {@link #MAX_RECIPES} recipes that best match the question; own recipes win ties. */
    static List<RecipeTemplate> best(List<RecipeTemplate> recipes, String question, Long userId) {
        Set<String> words = words(question);
        ToDoubleFunction<RecipeTemplate> intent = intent(question);
        Comparator<RecipeTemplate> order = Comparator
                .comparingInt((RecipeTemplate r) -> -matches(r, words))
                .thenComparingDouble(r -> -intent.applyAsDouble(r))
                .thenComparing(r -> !r.isOwnedBy(userId));
        return recipes.stream().sorted(order).limit(MAX_RECIPES).toList();
    }

    private static int matches(RecipeTemplate recipe, Set<String> words) {
        if (words.isEmpty()) return 0;
        Set<String> own = words(recipe.getName() + " " + (recipe.getDescription() == null ? "" : recipe.getDescription()));
        int count = 0;
        for (String word : words) {
            if (own.contains(word)) count++;
        }
        return count;
    }

    /** How well a recipe fits the nutrient the question is about (higher is better); 0 for every recipe when none. */
    static ToDoubleFunction<RecipeTemplate> intent(String question) {
        String q = question == null ? "" : question.toLowerCase(Locale.ROOT);
        Function<RecipeTemplate, NutritionInfo> n = EffectiveNutrition::of;
        if (q.contains("protein")) {
            return r -> ratio(n.apply(r), NutritionInfo::getProteinGrams);
        }
        if (q.contains("fiber") || q.contains("fibre")) {
            return r -> ratio(n.apply(r), NutritionInfo::getFiberGrams);
        }
        if (q.contains("sodium") || q.contains("salt") || q.contains("blood pressure") || q.contains("hypertension")) {
            return r -> lowIsGood(n.apply(r), NutritionInfo::getSodiumMilligrams);
        }
        if (q.contains("carb") || q.contains("keto") || q.contains("diabet") || q.contains("sugar")) {
            return r -> lowIsGood(n.apply(r), NutritionInfo::getCarbohydratesGrams);
        }
        if (q.contains("low fat") || q.contains("low-fat") || q.contains("cholesterol")) {
            return r -> lowIsGood(n.apply(r), NutritionInfo::getFatGrams);
        }
        if (q.contains("calorie") || q.contains("light") || q.contains("weight") || q.contains("healthy")) {
            return r -> lowIsGood(n.apply(r), NutritionInfo::getCalories);
        }
        return r -> 0;
    }

    /** Grams of a nutrient per 100 kcal: favours dense sources over big portions. */
    private static double ratio(NutritionInfo n, Function<NutritionInfo, Double> field) {
        if (n == null || field.apply(n) == null) return -1;
        double kcal = n.getCalories() == null || n.getCalories() <= 0 ? 100 : n.getCalories();
        return field.apply(n) * 100 / kcal;
    }

    private static double lowIsGood(NutritionInfo n, Function<NutritionInfo, Double> field) {
        if (n == null || field.apply(n) == null) return -Double.MAX_VALUE;
        return -field.apply(n);
    }

    static Set<String> words(String text) {
        Set<String> words = new LinkedHashSet<>();
        if (text == null) return words;
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (raw.length() < 3 || STOP_WORDS.contains(raw)) continue;
            words.add(raw.endsWith("s") && raw.length() > 3 ? raw.substring(0, raw.length() - 1) : raw);
        }
        return words;
    }

    private static List<String> ingredientNames(List<Process> processes, Map<Long, String> catalog) {
        Map<String, Integer> uses = new HashMap<>();
        Map<String, String> display = new LinkedHashMap<>();
        for (Process process : processes) {
            if (process.getNodes() == null) continue;
            for (Process.ProcessNode node : process.getNodes()) {
                if (node == null || node.getKind() != ProcessNodeKind.STEP) continue;
                for (Map<?, ?> line : RecipeRequirementCalculator.ingredientLines(node)) {
                    Object ref = line.get("ingredientId");
                    Long id = RecipeRequirementCalculator.parseId(ref == null ? null : String.valueOf(ref));
                    Object custom = line.get("customIngredientName");
                    String name = id != null ? catalog.get(id) : custom == null ? null : String.valueOf(custom);
                    if (!StringUtils.hasText(name)) continue;
                    String key = name.trim().toLowerCase(Locale.ROOT);
                    display.putIfAbsent(key, name.trim());
                    uses.merge(key, 1, Integer::sum);
                }
            }
        }
        return display.keySet().stream()
                .sorted(Comparator.comparingInt((String key) -> -uses.get(key)))
                .limit(MAX_INGREDIENTS_PER_RECIPE)
                .map(display::get)
                .toList();
    }

    private static int stepCount(List<Process> processes) {
        int steps = 0;
        for (Process process : processes) {
            if (process.getNodes() == null) continue;
            for (Process.ProcessNode node : process.getNodes()) {
                if (node != null && node.getKind() == ProcessNodeKind.STEP) steps++;
            }
        }
        return steps;
    }
}
