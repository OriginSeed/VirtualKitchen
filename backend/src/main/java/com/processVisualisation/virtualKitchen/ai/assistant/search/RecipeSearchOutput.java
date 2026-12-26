package com.processVisualisation.virtualKitchen.ai.assistant.search;

import java.util.List;
import java.util.Map;

/**
 * What the model returns for an AI recipe search, and the JSON schema that asks for it.
 *
 * @param summary one sentence for the user about what was found, or what would fit when nothing does
 * @param matches the recipes that fit, best first
 */
public record RecipeSearchOutput(String summary, List<Match> matches) {

    public static final String SCHEMA_NAME = "recipe_search";

    public record Match(Long recipeId, String reason) {
    }

    public static Map<String, Object> jsonSchema() {
        Map<String, Object> match = Map.of(
                "type", "object",
                "properties", Map.of("recipeId", Map.of("type", "integer"), "reason", Map.of("type", "string")),
                "required", List.of("recipeId", "reason"),
                "additionalProperties", false);
        return Map.of(
                "type", "object",
                "properties", Map.of("summary", Map.of("type", "string"), "matches", Map.of("type", "array", "items", match)),
                "required", List.of("summary", "matches"),
                "additionalProperties", false);
    }
}
