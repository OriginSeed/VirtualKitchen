package com.processVisualisation.virtualKitchen.ai.assistant.model;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A user's saved conversation with the recipe assistant: one general thread, one per recipe version, and one per new
 * recipe being written. Only the latest {@link #MAX_MESSAGES} messages are kept; "New chat" deletes the thread.
 */
@Data
@Document(collection = "assistant_threads")
@CompoundIndex(name = AssistantThread.INDEX, def = "{'userId': 1, 'scope': 1, 'recipeId': 1, 'conversationId': 1}", unique = true)
public class AssistantThread {

    static final String INDEX = "user_scope_recipe_conversation";
    /** The index before each new recipe had its own conversation: it allowed one CREATE thread per user. */
    static final String FORMER_INDEX = "user_scope_recipe";

    public static final int MAX_MESSAGES = 30;
    /** Stands for a message's {@link Message#getDraft() draft} in {@link Applied#suggestionIds()}. */
    public static final String DRAFT_ID = "draft";

    @Id
    private String id;

    private Long userId;
    private AssistantScope scope;
    /** The recipe version for {@link AssistantScope#RECIPE}; null for {@link AssistantScope#GLOBAL}. */
    private Long recipeId;
    /**
     * {@link AssistantScope#CREATE} only: the new recipe the conversation belongs to, so recipes written in two tabs or
     * on two devices each keep their own. Null for the other scopes, and for a client that doesn't send one.
     */
    private String conversationId;

    private List<Message> messages = new ArrayList<>();

    private Instant createdAt;
    private Instant updatedAt;

    public enum Role { USER, ASSISTANT }

    @Data
    public static class Message {
        private String id;
        /** USER: the client's id for this message; sending it again returns the stored answer. */
        private String clientMessageId;
        private Role role;
        private String text;
        /** USER: the one-off focus chips sent with this message, such as "Low sodium". */
        private List<String> context = new ArrayList<>();
        /** ASSISTANT, recipe threads only: improvements the user can pick and apply. */
        private List<Suggestion> suggestions = new ArrayList<>();
        /** ASSISTANT, general thread only: recipes the reply talks about. */
        private List<RecipeRef> recipeRefs = new ArrayList<>();
        /** ASSISTANT: short questions the user might ask next. */
        private List<String> followUps = new ArrayList<>();
        /** ASSISTANT: set once the user applied some of {@link #suggestions}. */
        private Applied applied;
        /** ASSISTANT: recipe ideas that fit the request; in a recipe thread, other ways to make it (or another dish). */
        private List<RecipeIdea> ideas = new ArrayList<>();
        /** ASSISTANT, creator and recipe threads: the whole recipe as it stands after this reply (null when none). */
        private RecipeDraft draft;
        /** ASSISTANT, recipe threads only: the reply is about another dish, so it can't be applied to this recipe. */
        private boolean differentDish;
        /** ASSISTANT: true when the message was not about food or cooking and the reply declined it. */
        private boolean offTopic;
        private Instant createdAt;
    }

    /**
     * @param source   EXISTING (a recipe the user can open, see {@code recipeId}), CLASSIC (a well-known dish) or NEW
     * @param recipeId the existing recipe, only for EXISTING
     */
    public record RecipeIdea(String id, String title, String summary, String whyItFits, String source, Long recipeId,
                             String recipeName) {
    }

    public record RecipeDraft(String title, String description, Integer servings, Integer totalMinutes,
                              List<DraftIngredient> ingredients, List<String> steps, List<String> tips) {
    }

    public record DraftIngredient(String name, String quantity, String unit, String note) {
    }

    /**
     * @param kind REDUCE, REPLACE, REMOVE, ADD, METHOD, PORTION or OTHER
     */
    public record Suggestion(String id, String title, String kind, String rationale, String impact) {
    }

    public record RecipeRef(Long recipeId, String name, boolean mine, String reason) {
    }

    /**
     * @param suggestionIds the applied suggestions, or {@link #DRAFT_ID} for the message's whole recipe
     * @param versionId the recipe version the improvements went into (a new version, or the same one)
     */
    public record Applied(List<String> suggestionIds, Long versionId, Integer versionNumber, Instant at) {
    }
}
