package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import java.util.Arrays;
import java.util.NoSuchElementException;

/** The languages Cook mode can be shown in besides English. */
public enum CookLanguage {

    TE("te", "Telugu", Character.UnicodeScript.TELUGU),
    HI("hi", "Hindi", Character.UnicodeScript.DEVANAGARI);

    private final String code;
    private final String englishName;
    private final Character.UnicodeScript script;

    CookLanguage(String code, String englishName, Character.UnicodeScript script) {
        this.code = code;
        this.englishName = englishName;
        this.script = script;
    }

    public String code() {
        return code;
    }

    public String englishName() {
        return englishName;
    }

    public static CookLanguage of(String code) {
        return Arrays.stream(values()).filter(language -> language.code.equals(code)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("Unknown Cook mode language: " + code));
    }

    /** Whether more than half of the text's letters are in this language's own script (true without any letter). */
    public boolean isMostlyIn(String text) {
        long letters = text.codePoints().filter(Character::isLetter).count();
        long own = text.codePoints().filter(Character::isLetter)
                .filter(letter -> Character.UnicodeScript.of(letter) == script).count();
        return letters == 0 || own * 2 > letters;
    }
}
