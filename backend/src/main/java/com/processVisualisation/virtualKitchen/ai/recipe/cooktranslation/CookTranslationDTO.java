package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import java.util.Map;

/**
 * A recipe's Cook mode texts in one language, or what is needed to get them.
 *
 * @param changed   steps and checks that have no translation of their current texts
 * @param running   whether it is being made right now
 * @param canCreate whether this user may make it (only the recipe's owner)
 * @param credits   what making or updating everything that is missing costs this user, the voice included
 * @param texts     the translated fields by text id (see {@link CookText#id()}); only when READY
 * @param voice     the steps' voice in this language
 */
public record CookTranslationDTO(String language, Status status, int changed, boolean running, boolean canCreate,
                                 int credits, Map<String, Map<String, String>> texts, Voice voice) {

    /** @param missing steps whose current words nobody has spoken yet */
    public record Voice(VoiceStatus status, int missing) {
    }

    public enum VoiceStatus {
        /** Not offered: the recipe has no English voice either, or the language's voice is switched off. */
        NONE,
        MISSING,
        /** Some steps could not be spoken; the others play. */
        FAILED,
        /** In the background; steps play as they get ready. */
        MAKING,
        READY
    }

    public enum Status {
        /** Never made. */
        MISSING,
        /** Made, but the recipe's texts changed since. */
        OUTDATED,
        READY
    }
}
