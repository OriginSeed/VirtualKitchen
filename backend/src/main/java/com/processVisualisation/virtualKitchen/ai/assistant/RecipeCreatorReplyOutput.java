package com.processVisualisation.virtualKitchen.ai.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the model returns for one recipe-creator turn (read leniently by {@code AiJsonResponseSupport}), and the JSON
 * schema that asks for it. Every field is required so strict providers accept the schema: "draft" is a list with no
 * item (no draft) or one item, rather than a nullable object, which not every provider supports.
 */
public record RecipeCreatorReplyOutput(String reply, Boolean offTopic, List<IdeaOut> ideas, List<DraftOut> draft,
                                       List<String> followUps) {

    public static final String SCHEMA_NAME = "recipe_creator_reply";

    public static final List<String> IDEA_SOURCES = List.of("EXISTING", "CLASSIC", "NEW");

    /**
     * @param recipeId the "#id" of a listed recipe for EXISTING ideas, otherwise 0
     */
    public record IdeaOut(String title, String summary, String whyItFits, String source, Long recipeId) {
    }

    public record DraftOut(String title, String description, Integer servings, Integer totalMinutes,
                           List<IngredientOut> ingredients, List<String> steps, List<String> tips) {
    }

    public record IngredientOut(String name, String quantity, String unit, String note) {
    }

    public static Map<String, Object> jsonSchema() {
        return object(props(
                "reply", Map.of("type", "string"),
                "offTopic", Map.of("type", "boolean"),
                "ideas", Map.of("type", "array", "items", ideaSchema()),
                "draft", Map.of("type", "array", "items", draftSchema()),
                "followUps", Map.of("type", "array", "items", Map.of("type", "string"))));
    }

    /** One {@link IdeaOut}; also used by the recipe assistant's reply. */
    static Map<String, Object> ideaSchema() {
        return object(props(
                "title", Map.of("type", "string"),
                "summary", Map.of("type", "string"),
                "whyItFits", Map.of("type", "string"),
                "source", Map.of("type", "string", "enum", IDEA_SOURCES),
                "recipeId", Map.of("type", "integer")));
    }

    /** One {@link DraftOut}; also used by the recipe assistant's reply. */
    static Map<String, Object> draftSchema() {
        Map<String, Object> ingredient = object(props(
                "name", Map.of("type", "string"),
                "quantity", Map.of("type", "string"),
                "unit", Map.of("type", "string"),
                "note", Map.of("type", "string")));
        Map<String, Object> strings = Map.of("type", "array", "items", Map.of("type", "string"));
        return object(props(
                "title", Map.of("type", "string"),
                "description", Map.of("type", "string"),
                "servings", Map.of("type", "integer"),
                "totalMinutes", Map.of("type", "integer"),
                "ingredients", Map.of("type", "array", "items", ingredient),
                "steps", strings,
                "tips", strings));
    }

    private static Map<String, Object> props(Object... keyValues) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) out.put((String) keyValues[i], keyValues[i + 1]);
        return out;
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(properties.keySet()));
        schema.put("additionalProperties", false);
        return schema;
    }
}
