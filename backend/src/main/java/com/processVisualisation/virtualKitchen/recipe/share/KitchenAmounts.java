package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider.UnitDefinition;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Amounts as recipes write them: "1½ cups", "8 leaves", "250 g". The app words its own recipe pages the same way (see
 * {@code kitchenAmount.ts} in packages/core); this is for the shared page, whose text is put together here.
 */
final class KitchenAmounts {

    /** Measured on a scale or in a jug, so read as decimals: "1.5 kg", not "1½ kg". */
    private static final Set<String> DECIMAL_UNITS = Set.of("mg", "g", "kg", "ml", "l", "cm");

    private record Fraction(double size, String sign) {
    }

    private static final List<Fraction> FRACTIONS = List.of(
            new Fraction(1 / 8d, "⅛"), new Fraction(1 / 6d, "⅙"), new Fraction(1 / 4d, "¼"), new Fraction(1 / 3d, "⅓"),
            new Fraction(3 / 8d, "⅜"), new Fraction(1 / 2d, "½"), new Fraction(5 / 8d, "⅝"), new Fraction(2 / 3d, "⅔"),
            new Fraction(3 / 4d, "¾"), new Fraction(5 / 6d, "⅚"), new Fraction(7 / 8d, "⅞"));

    /** Fractions are often stored rounded (0.33), and adding them up adds what that leaves out. */
    private static final double ROUNDING = 0.016;

    private KitchenAmounts() {
    }

    /** The amount with its unit; {@code unit} null is a plain count ("2", "½"). */
    static String format(double quantity, UnitDefinition unit) {
        if (unit == null) {
            return fraction(quantity);
        }
        if (DECIMAL_UNITS.contains(unit.id())) {
            return decimal(quantity) + " " + unit.shortLabel();
        }
        // Less than the smallest spoon holds.
        if (unit.id().equals("tsp") && quantity < 0.1) {
            return "1 pinch";
        }
        return fraction(quantity) + " " + (isSeveral(quantity) && isWord(unit) ? plural(unit.shortLabel()) : unit.shortLabel());
    }

    /** Whether it reads as more than one: 1.01 is still "1". */
    static boolean isSeveral(double quantity) {
        return quantity > 1 && !fraction(quantity).equals("1");
    }

    /** More than one, by the last word: "onion" becomes "onions", "bay leaf" "bay leaves". A plural stays as it is. */
    static String plural(String words) {
        String lower = words.toLowerCase(Locale.ROOT);
        String allButLast = words.isEmpty() ? "" : words.substring(0, words.length() - 1);
        if (lower.matches(".*(?:s|zucchini)")) return words;
        if (lower.matches(".*(?:lea|loa|hal)f")) return allButLast + "ves";
        if (lower.matches(".*[^aeiou]y")) return allButLast + "ies";
        if (lower.matches(".*(?:x|z|ch|sh|chili|potato|tomato|mango)")) return words + "es";
        return words + "s";
    }

    /** Whether the unit is shown as a word ("cup") rather than an abbreviation ("tbsp"). */
    private static boolean isWord(UnitDefinition unit) {
        return unit.label().split(" [(/]")[0].equalsIgnoreCase(unit.shortLabel());
    }

    /** 0.5 becomes "½", 1.25 "1¼", 0.33 "⅓"; one that is no such fraction stays a decimal. */
    private static String fraction(double value) {
        long whole = (long) Math.floor(value + ROUNDING);
        double rest = value - whole;
        if (whole > 0 && rest <= ROUNDING) {
            return String.valueOf(whole);
        }
        return FRACTIONS.stream()
                .filter(fraction -> Math.abs(rest - fraction.size()) <= ROUNDING)
                .findFirst()
                .map(fraction -> (whole > 0 ? whole : "") + fraction.sign())
                .orElseGet(() -> decimal(value));
    }

    /** Two decimals at most, but a tiny amount keeps its first digit instead of becoming 0. */
    private static String decimal(double value) {
        BigDecimal exact = BigDecimal.valueOf(value);
        BigDecimal rounded = value < 0.01 ? exact.round(new MathContext(1)) : exact.setScale(2, RoundingMode.HALF_UP);
        return rounded.stripTrailingZeros().toPlainString();
    }
}
