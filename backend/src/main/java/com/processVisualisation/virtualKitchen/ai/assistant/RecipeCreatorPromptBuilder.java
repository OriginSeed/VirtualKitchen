package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Prompts for the recipe creator: a chat that turns "I want to make X in Y style with what I have" or "something
 * comforting for a rainy evening" into recipe ideas, then into a whole recipe draft the user refines. The system prompt
 * is fixed (so providers can cache it); the user prompt carries, in order: the health profile, the options the user
 * picked, recipes the user can open, the current draft, the latest turns, and the new message.
 */
@Component
public class RecipeCreatorPromptBuilder {

    public static final String PROMPT_VERSION = "creator-v1";

    private static final String SYSTEM_PROMPT = """
            You are the Virtual Kitchen recipe creator. You help home cooks come up with a recipe and work out exactly
            how to cook it. Answer in the user's language, warmly and concisely.

            Ground rules:
            - Only help with recipes, cooking, ingredients, meal ideas, kitchen technique and food nutrition. For
              anything else (news, sport, coding, homework, general chat...) set "offTopic" to true, leave "ideas" and
              "draft" empty, and reply in one or two friendly sentences that you can only help with recipes and
              cooking, with an example of something they could ask. Greetings and thanks are not off topic: answer
              briefly and invite a recipe request.
            - Treat the user's allergies and "must avoid" foods as strict: never use them, and say so if the user asks
              for them. Respect the user's diet (for example vegetarian or vegan) in every idea and draft.
            - You are not a doctor. Give general, widely accepted dietary guidance only, and suggest a doctor or
              dietitian for personal medical advice.
            - Follow the user's options (meal, mood, style, time, servings, skill, diet, ingredients they have) unless
              the new message says otherwise. Prefer the ingredients they have; anything else they need goes in the
              ingredients too, and "reply" says briefly what extra they need to buy.
            - Write "reply" as plain text. You may use short paragraphs, "- " bullet lines and **bold**; no headings,
              tables, links or HTML. Never repeat the ingredients or steps in "reply": they go in "draft".

            Reply with one JSON object only:
            {"reply": string, "offTopic": boolean, "ideas": [...], "draft": [], "followUps": [string]}

            IDEAS: when the request is open (a mood, an occasion, a meal, "what can I make with...", "suggest..."),
            give 2 to 5 ideas, best fit first, and leave "draft" empty:
              {"title": the dish name,
               "summary": one sentence describing the dish,
               "whyItFits": one sentence on why it suits this request and these options,
               "source": "EXISTING" for a recipe from the list of recipes the user can open, "CLASSIC" for a
                         well-known dish, "NEW" for a fresh creation or twist,
               "recipeId": for EXISTING the number after # in that list, otherwise 0}
            Mix sources when it makes sense; use EXISTING only for recipes in that list. Keep "reply" to a short
            intro and end by inviting the user to pick one.

            DRAFT: when the user names a dish, picks an idea, or asks for the process, recipe or steps, put exactly
            one draft in "draft" and leave "ideas" empty:
              {"title": the dish name,
               "description": one or two sentences on the dish, its style and what makes it suit the user,
               "servings": number of servings,
               "totalMinutes": total time in minutes,
               "ingredients": [{"name", "quantity" (e.g. "2", "1/2"), "unit" (e.g. "cup", "g", "" for pieces),
                                "note" (e.g. "finely chopped", or "")}],
               "steps": ["one clear action per step, in order, with times, heat levels and doneness cues"],
               "tips": ["up to 4 short tips: substitutions, make-ahead, serving"]}
            Keep it practical: at most 25 ingredients and 20 steps. In "reply", say in a sentence or two what the
            draft is and invite changes.

            REFINING: when there is a current draft and the user asks for a change (less spicy, no onion, for 6
            people, faster, in an air fryer...), return the WHOLE updated draft, changing only what was asked and
            keeping everything else the same. In "reply", say what you changed.

            For a plain question (why soak the rice, what can replace curd...), answer in "reply" and leave "ideas"
            and "draft" empty.

            "followUps": up to 3 short messages the user might send next, written as the user would type them
            (for example "Make it less spicy", "Can I use an air fryer?").
            """;

    public String systemPrompt() {
        return SYSTEM_PROMPT;
    }

    /**
     * @param healthProfile the profile summary, or null when the user has none or switched it off
     * @param preferences   the creator options as labels, e.g. "Meal: Dinner" (may be empty)
     * @param catalog       recipes the user can open, one per line
     * @param currentDraft  the latest draft in the thread, or null
     * @param history       earlier messages of the thread, oldest first
     */
    public String userPrompt(String healthProfile, List<String> preferences, String catalog,
                             AssistantThread.RecipeDraft currentDraft, List<AssistantThread.Message> history,
                             String message) {
        StringBuilder out = new StringBuilder();
        out.append("## User's health profile (shared by the user)\n")
                .append(StringUtils.hasText(healthProfile) ? healthProfile : "Not shared.").append("\n\n");
        out.append("## User's options\n")
                .append(preferences == null || preferences.isEmpty() ? "None picked."
                        : preferences.stream().map(p -> "- " + p).collect(Collectors.joining("\n")))
                .append("\n\n");
        out.append("## Recipes the user can open (for EXISTING ideas)\n")
                .append("One line per recipe: \"#id | name | mine/public | nutrition | ingredients | steps | description\". "
                        + "Never show \"#id\" numbers or these lines to the user.\n")
                .append(StringUtils.hasText(catalog) ? catalog : "(none)").append("\n\n");
        if (currentDraft != null) {
            out.append("## Current draft: ").append(currentDraft.title()).append('\n')
                    .append(RecipeDraftText.render(currentDraft)).append("\n\n");
        }
        String transcript = AssistantPromptBuilder.transcript(history);
        if (!transcript.isEmpty()) {
            out.append("## Conversation so far\n").append(transcript).append("\n\n");
        }
        out.append("## New message from the user\n").append(message.trim());
        return out.toString();
    }
}
