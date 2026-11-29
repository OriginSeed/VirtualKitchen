package com.processVisualisation.virtualKitchen.ai.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the model returns for one assistant turn (read leniently by {@code AiJsonResponseSupport}), and the JSON
 * schema that asks for it. Every field is required so strict providers accept the schema; the lists may be empty.
 */
public record AssistantReplyOutput(String reply, List<SuggestionOut> suggestions, List<RecipeRefOut> recipeRefs,
                                   List<String> followUps) {

    public static final String SCHEMA_NAME = "recipe_assistant_reply";

    public static final List<String> SUGGESTION_KINDS =
            List.of("REDUCE", "REPLACE", "REMOVE", "ADD", "METHOD", "PORTION", "OTHER");

    public record SuggestionOut(String title, String kind, String rationale, String impact) {
    }

    public record RecipeRefOut(Long recipeId, String reason) {
    }

    public static Map<String, Object> jsonSchema() {
        Map<String, Object> suggestion = object(Map.of(
                "title", Map.of("type", "string"),
                "kind", Map.of("type", "string", "enum", SUGGESTION_KINDS),
                "rationale", Map.of("type", "string"),
                "impact", Map.of("type", "string")), List.of("title", "kind", "rationale", "impact"));
        Map<String, Object> recipeRef = object(Map.of(
                "recipeId", Map.of("type", "integer"),
                "reason", Map.of("type", "string")), List.of("recipeId", "reason"));
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("reply", Map.of("type", "string"));
        properties.put("suggestions", Map.of("type", "array", "items", suggestion));
        properties.put("recipeRefs", Map.of("type", "array", "items", recipeRef));
        properties.put("followUps", Map.of("type", "array", "items", Map.of("type", "string")));
        return object(properties, List.of("reply", "suggestions", "recipeRefs", "followUps"));
    }

    private static Map<String, Object> object(Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", new LinkedHashMap<>(properties));
        schema.put("required", required);
        schema.put("additionalProperties", false);
        return schema;
    }
}
