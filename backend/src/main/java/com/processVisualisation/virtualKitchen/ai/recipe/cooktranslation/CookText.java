package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * One thing Cook mode shows, with its English texts by field.
 *
 * @param id     {@code <processId>:<nodeId>} for a step or check, {@code process:<processId>} for a part's name, or
 *               {@code name:<English name in lower case>} for an ingredient or another short name
 * @param fields the texts, none of them blank
 */
public record CookText(String id, Map<String, String> fields) {

    static final String PROCESS_PREFIX = "process:";
    static final String NAME_PREFIX = "name:";
    static final String TITLE = "title";
    static final String SPOKEN = "spoken";
    static final String DETAILS = "details";
    static final String RESULT = "result";
    static final String QUESTION = "question";
    static final String YES = "yes";
    static final String NO = "no";
    static final String NOTES = "notes";
    static final String NAME = "name";

    /** Whether this is a step or a check, not just a name. */
    boolean isNode() {
        return !id.startsWith(PROCESS_PREFIX) && !id.startsWith(NAME_PREFIX);
    }

    /** Changes exactly when one of the English texts does. It holds no ids, so a copied recipe keeps it. */
    String fingerprint() {
        StringBuilder all = new StringBuilder();
        new TreeMap<>(fields).forEach((field, text) ->
                all.append(field).append('=').append(text.length()).append(':').append(text).append('|'));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(all.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
