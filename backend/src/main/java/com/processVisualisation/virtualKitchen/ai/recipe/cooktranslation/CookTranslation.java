package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A recipe's Cook mode texts in one language. The recipe itself never changes for it. */
@Data
@Document(collection = "cook_translation")
public class CookTranslation {

    /** {@code <recipeId>:<language>}: one record for each, however many requests come at once. */
    @Id
    private String id;

    @Indexed
    private Long recipeId;

    private String language;
    private List<Item> items = new ArrayList<>();

    /** Set while a translation is being made: whose it is, and until when it counts as alive. */
    private String runToken;
    private Instant runningUntil;

    private Instant updatedAt;

    /**
     * @param id          see {@link CookText#id()}
     * @param fingerprint of the English texts it was made from
     * @param texts       the translated texts by field
     */
    public record Item(String id, String fingerprint, Map<String, String> texts) {
    }

    public static String idOf(Long recipeId, CookLanguage language) {
        return recipeId + ":" + language.code();
    }
}
