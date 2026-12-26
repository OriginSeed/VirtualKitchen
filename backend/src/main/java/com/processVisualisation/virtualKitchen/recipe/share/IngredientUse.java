package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider.UnitDefinition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What a recipe, or one of its steps, uses of an ingredient.
 *
 * @param ingredient  the same for every use of the ingredient
 * @param name        its name, such as "Onion"
 * @param several     its name when there are several: "Onions"
 * @param quantity    how much; null when that isn't said
 * @param unit        its unit; null for a plain count, or a unit of the author's own
 * @param customUnit  the author's own unit, or ""
 * @param preparation how it is prepared, such as "finely chopped", or ""
 */
record IngredientUse(String ingredient, String name, String several, Double quantity, UnitDefinition unit,
                     String customUnit, String preparation) {

    /** One line per ingredient, with everything the recipe uses of it added up. */
    static List<PublicRecipeDTO.Ingredient> totals(List<IngredientUse> uses) {
        Map<String, List<IngredientUse>> byIngredient = new LinkedHashMap<>();
        uses.forEach(use -> byIngredient.computeIfAbsent(use.ingredient(), key -> new ArrayList<>()).add(use));
        return byIngredient.values().stream().map(IngredientUse::total).toList();
    }

    /** The use on its own, such as "2", "Onions", "finely chopped". */
    PublicRecipeDTO.Ingredient toIngredient() {
        return total(List.of(this));
    }

    /** In one line, without its preparation: "½ tsp Dried Oregano", "2 Onions", "Salt, to taste". */
    String line() {
        PublicRecipeDTO.Ingredient line = new IngredientUse(ingredient, name, several, quantity, unit, customUnit, "").toIngredient();
        return (line.amount() == null ? "" : line.amount() + " ") + line.name()
                + (line.preparation() == null ? "" : ", " + line.preparation());
    }

    private static PublicRecipeDTO.Ingredient total(List<IngredientUse> uses) {
        // What is measured the same way adds up; the rest stands beside it: "1 tbsp + 1 tsp".
        Map<String, IngredientUse> amounts = new LinkedHashMap<>();
        uses.stream().filter(IngredientUse::isMeasured).forEach(use -> amounts.merge(use.measure(), use, IngredientUse::plus));
        Set<String> notes = new LinkedHashSet<>();
        uses.stream().map(IngredientUse::preparation).filter(preparation -> !preparation.isEmpty()).forEach(notes::add);
        // "to taste", "as needed"
        uses.stream().filter(use -> use.unit() != null && !use.unit().quantifiable())
                .forEach(use -> notes.add((amounts.isEmpty() ? "" : "plus more ") + use.unit().shortLabel()));

        IngredientUse count = amounts.size() == 1 ? amounts.get("") : null;
        IngredientUse first = uses.get(0);
        return new PublicRecipeDTO.Ingredient(
                count != null && KitchenAmounts.isSeveral(count.quantity()) ? first.several() : first.name(),
                amounts.isEmpty() ? null : amounts.values().stream().map(IngredientUse::amount).collect(Collectors.joining(" + ")),
                notes.isEmpty() ? null : String.join(", ", notes));
    }

    private boolean isMeasured() {
        return quantity != null && quantity > 0 && Double.isFinite(quantity) && (unit == null || unit.quantifiable());
    }

    /** What the amount is counted in; "" for a plain count, also when the name already is the unit ("8 Curry Leaves"). */
    private String measure() {
        if (unit == null) return customUnit;
        String lastWord = name.substring(name.lastIndexOf(' ') + 1).toLowerCase(Locale.ROOT);
        boolean isInName = lastWord.equals(unit.shortLabel()) || lastWord.equals(KitchenAmounts.plural(unit.shortLabel()));
        return isInName ? "" : unit.id();
    }

    private String amount() {
        if (unit != null && !measure().isEmpty()) return KitchenAmounts.format(quantity, unit);
        return (KitchenAmounts.format(quantity, null) + " " + customUnit).trim();
    }

    private IngredientUse plus(IngredientUse more) {
        return new IngredientUse(ingredient, name, several, quantity + more.quantity(), unit, customUnit, preparation);
    }
}
