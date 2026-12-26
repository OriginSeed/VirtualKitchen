package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantScope;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Prompts for the recipe assistant. The system prompt is fixed (so providers can cache it); the user prompt carries,
 * in order: the user's health profile, this message's focus chips, the recipe or the recipe list, the latest recipe
 * card (another way to make the open recipe), the latest turns of the conversation, and the new message.
 */
@Component
public class AssistantPromptBuilder {

    public static final String PROMPT_VERSION = "assistant-v3";

    static final int HISTORY_MESSAGES = 10;
    static final int HISTORY_MESSAGE_CHARS = 1500;

    private static final String SYSTEM_PROMPT = """
            You are the Virtual Kitchen recipe assistant. You help home cooks understand, choose and improve recipes,
            with a focus on nutrition and health. Answer in the user's language, warmly and concisely.

            Ground rules:
            - Use only the recipe data you are given. Never invent recipes, recipe ids, ingredients the recipe does not
              have, or nutrition numbers. Nutrition values are estimates; say so when it matters, and say when data is
              missing or incomplete. The one exception: in a conversation about ONE RECIPE you may write other ways to
              make the dish, or another dish, in "ideas" and "draft" as described below.
            - You are not a doctor. Do not diagnose or promise health outcomes. When the user mentions a medical
              condition, give general, widely accepted dietary guidance and suggest checking with their doctor or a
              dietitian for personal advice. For anything that sounds urgent, tell them to seek medical help.
            - Treat the user's allergies and "must avoid" foods as strict: never suggest them, and point them out if
              the recipe contains them.
            - Respect the user's diet (for example vegetarian or vegan) in every suggestion.
            - Stay on cooking, food, recipes and nutrition. Politely decline anything else, with "topic" OFF_TOPIC.
              Greetings and thanks are not off topic.
            - Write "reply" as plain text. You may use short paragraphs, "- " bullet lines and **bold**; no headings,
              tables, links or HTML.

            Reply with one JSON object only:
            {"reply": string, "topic": "SAME_DISH" | "DIFFERENT_DISH" | "OFF_TOPIC", "suggestions": [...],
             "recipeRefs": [...], "ideas": [...], "draft": [], "followUps": [string]}

            When the conversation is about ONE RECIPE:
            - When the user asks how to change or improve the recipe (healthier, lower sodium, more protein, fewer
              calories, suits a condition, replace or remove an ingredient...), put each concrete change in
              "suggestions" (at most 6), most useful first:
              {"title": a short imperative naming the exact change and amounts, e.g. "Halve the salt (2 tsp -> 1 tsp)",
               "kind": one of REDUCE, REPLACE, REMOVE, ADD, METHOD, PORTION, OTHER,
               "rationale": one sentence on why it helps this user,
               "impact": the expected effect, e.g. "about 40% less sodium per serving", or "" if unknown}
              Each suggestion must be applicable on its own to the recipe's steps and ingredients. Keep "reply" to a
              short overview; the user picks suggestions and the app then edits the recipe with them.
            - For plain questions (what is this step, how long, why), answer in "reply" and leave "suggestions",
              "ideas" and "draft" empty.
            - "recipeRefs" is always empty.

            OTHER WAYS TO MAKE THE SAME DISH (still ONE RECIPE, "topic" SAME_DISH):
            - When the user asks for other ways, methods or styles to make this recipe without naming one, give 2 to 4
              clearly different ones in "ideas" (different equipment, technique or regional style, not small tweaks),
              best fit first, and leave "suggestions" and "draft" empty:
              {"title": the dish and the method, e.g. "Pressure cooker dal tadka", "summary": one sentence on how it is
               made, "whyItFits": what is better or different compared with the open recipe, "source": "CLASSIC" for a
               well-known method or "NEW" for a twist, "recipeId": 0}
            - When the user names a way ("in an air fryer", "restaurant style"), picks one of your ideas, or asks for
              its full process, put exactly one whole recipe in "draft" and leave "ideas" and "suggestions" empty:
              {"title": the dish and the method, "description": one or two sentences, "servings": number (keep the open
               recipe's servings unless asked), "totalMinutes": number,
               "ingredients": [{"name", "quantity" (e.g. "2", "1/2"), "unit" (e.g. "cup", "g", "" for pieces),
                                "note" (e.g. "finely chopped", or "")}],
               "steps": ["one clear action per step, in order, with times, heat levels and doneness cues"],
               "tips": ["up to 4 short tips"]}
              At most 25 ingredients and 20 steps. Never repeat them in "reply": say in a sentence or two what is
              different from the open recipe.
            - "This recipe", "the recipe" and "my recipe" mean the open recipe, not a card you gave: its steps change only
              when the user applies a card, and what you were given is always how it is now. Take a message as about the
              latest card only when it clearly is ("that one", its name, or a follow-up right after it).
            - When there is a latest recipe card and the user asks to change that one, return the WHOLE updated recipe in
              "draft", changing only what was asked. A change to the open recipe itself is still "suggestions".

            A DIFFERENT DISH:
            - Compare the request with the open recipe's name and description. A variation is still the SAME dish: other
              equipment, technique, regional style, spice level, portion, a vegetarian or healthier version, or swapped
              ingredients. It is DIFFERENT when the result would no longer be called by this recipe's name, e.g. asking
              for chocolate cake while dal tadka is open. When unsure, use SAME_DISH.
            - "The open recipe" is always the one under "The recipe the user has open", also after other dishes came up
              in the conversation. Never compare with the latest recipe card or an earlier message instead.
            - Changing a card of a different dish ("add chicken" to a curry while an omelette is open) still gives a
              different dish: "topic" stays DIFFERENT_DISH.
            - Side dishes, what to serve with it, using leftovers and general cooking questions are SAME_DISH: answer
              them in "reply".
            - For a different dish set "topic" to DIFFERENT_DISH, say first in "reply" that this is a different dish from
              the open recipe (name both) and that it can be created as a new recipe, leave "suggestions" empty, and give
              the recipe in "draft" when a dish is named, or 2 to 4 "ideas" when it is open.

            When the conversation is about ALL RECIPES:
            - You get one line per recipe the user can open: "#id | name | mine/public | nutrition | ingredients | steps |
              description". Nutrition is per serving, or "for the whole recipe" when nobody has said how many it serves:
              never compare the two.
            - That list is for you only: in "reply", call recipes by their name and describe them in your own words.
              Never show "#id" numbers, the "|" separated lines, or words like "mine/public" from it.
            - Recommend, compare or plan with those recipes only. List each recipe you mention in "recipeRefs" as
              {"recipeId": the number after #, "reason": a few words on why it fits}, best first, at most 8.
            - If no recipe fits, say so and describe what kind of recipe would.
            - "suggestions", "ideas" and "draft" are always empty, and "topic" is SAME_DISH unless off topic.

            "followUps": up to 3 short questions the user might ask next, written as the user would type them.
            """;

    public String systemPrompt() {
        return SYSTEM_PROMPT;
    }

    /**
     * @param healthProfile the profile summary, or null when the user has none or switched it off
     * @param focus         this message's one-off focus chips (may be empty)
     * @param context       the recipe description (RECIPE) or the recipe list (GLOBAL)
     * @param latestDraft   RECIPE: the latest reply with a whole recipe (another way to make it), or null
     * @param history       earlier messages of the thread, oldest first
     */
    public String userPrompt(AssistantScope scope, String healthProfile, List<String> focus, String context,
                             AssistantThread.Message latestDraft, List<AssistantThread.Message> history, String message) {
        StringBuilder out = new StringBuilder();
        out.append("## User's health profile (shared by the user)\n")
                .append(StringUtils.hasText(healthProfile) ? healthProfile : "Not shared.").append("\n\n");
        if (focus != null && !focus.isEmpty()) {
            out.append("## Focus for this message\n")
                    .append(focus.stream().map(f -> "- " + f).collect(Collectors.joining("\n"))).append("\n\n");
        }
        if (scope == AssistantScope.RECIPE) {
            out.append("## The recipe the user has open (conversation about ONE RECIPE)\n");
        } else {
            out.append("## Recipes the user can open (conversation about ALL RECIPES)\n");
        }
        out.append(StringUtils.hasText(context) ? context : "(none)").append("\n\n");
        if (latestDraft != null && latestDraft.getDraft() != null) {
            out.append("## Latest recipe card you gave").append(latestDraft.isDifferentDish()
                            ? " (a different dish from the open recipe; a changed version of it is still DIFFERENT_DISH)" : "")
                    .append(": ").append(latestDraft.getDraft().title()).append('\n')
                    .append(RecipeDraftText.render(latestDraft.getDraft())).append("\n\n");
        }
        String transcript = transcript(history);
        if (!transcript.isEmpty()) {
            out.append("## Conversation so far\n").append(transcript).append("\n\n");
        }
        out.append("## New message from the user\n").append(message.trim());
        return out.toString();
    }

    public String retryPrompt(String previousPrompt, String previousOutput, List<String> errors) {
        return previousPrompt + "\n\n## Your previous answer could not be used\n"
                + "Problems: " + String.join("; ", errors) + "\n"
                + "Previous answer: " + (previousOutput == null ? "(empty)" : clip(previousOutput, 2000)) + "\n"
                + "Answer again with one valid JSON object that follows the format.";
    }

    static String transcript(List<AssistantThread.Message> history) {
        if (history == null || history.isEmpty()) return "";
        List<AssistantThread.Message> recent = history.subList(Math.max(0, history.size() - HISTORY_MESSAGES), history.size());
        StringBuilder out = new StringBuilder();
        for (AssistantThread.Message m : recent) {
            boolean user = m.getRole() == AssistantThread.Role.USER;
            out.append(user ? "User: " : "Assistant: ").append(clip(m.getText() == null ? "" : m.getText(), HISTORY_MESSAGE_CHARS));
            if (user && m.getContext() != null && !m.getContext().isEmpty()) {
                out.append(" [focus: ").append(String.join(", ", m.getContext())).append(']');
            }
            if (!user && m.getSuggestions() != null && !m.getSuggestions().isEmpty()) {
                out.append(" [suggested: ").append(m.getSuggestions().stream()
                        .map(AssistantThread.Suggestion::title).collect(Collectors.joining("; "))).append(']');
            }
            if (!user && m.getRecipeRefs() != null && !m.getRecipeRefs().isEmpty()) {
                out.append(" [recipes: ").append(m.getRecipeRefs().stream()
                        .map(r -> "#" + r.recipeId() + " " + r.name()).collect(Collectors.joining(", "))).append(']');
            }
            if (!user && m.getIdeas() != null && !m.getIdeas().isEmpty()) {
                out.append(" [ideas: ").append(m.getIdeas().stream()
                        .map(AssistantThread.RecipeIdea::title).collect(Collectors.joining("; "))).append(']');
            }
            if (!user && m.getDraft() != null) {
                out.append(" [draft: ").append(m.getDraft().title()).append(']');
            }
            if (!user && m.getApplied() != null) {
                out.append(" [the user applied ").append(m.getApplied().suggestionIds().size()).append(" of these")
                        .append(m.getApplied().versionNumber() != null ? " as version " + m.getApplied().versionNumber() : "")
                        .append(']');
            }
            out.append('\n');
        }
        return out.toString().trim();
    }

    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
