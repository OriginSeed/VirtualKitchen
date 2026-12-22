package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeCatalogDigestService.Candidate;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Checks and cleans a recipe-creator reply. Errors (worth a retry): an empty reply, a draft without a title,
 * ingredients or steps, and a draft too long to become a recipe. Everything else is repaired: idea links to recipes
 * the model was not shown become CLASSIC ideas, lists and fields are capped, and an off-topic reply carries no ideas
 * or draft.
 */
final class RecipeCreatorReplyValidator {

    static final int MAX_IDEAS = 5;
    static final int MAX_INGREDIENTS = 40;
    static final int MAX_STEPS = 40;
    static final int MAX_TIPS = 6;
    static final int MAX_FOLLOW_UPS = 3;
    static final int MAX_REPLY_LENGTH = 4000;
    static final int MAX_FIELD_LENGTH = 300;
    static final int MAX_STEP_LENGTH = 600;
    static final int MAX_INGREDIENT_FIELD = 80;

    private RecipeCreatorReplyValidator() {
    }

    record Result(boolean valid, List<String> errors, AssistantThread.Message message) {
    }

    static Result validate(RecipeCreatorReplyOutput output, Map<Long, Candidate> candidates) {
        if (output == null || !StringUtils.hasText(output.reply())) {
            return new Result(false, List.of("\"reply\" must be a non-empty string"), null);
        }
        AssistantThread.Message message = new AssistantThread.Message();
        message.setRole(AssistantThread.Role.ASSISTANT);
        message.setText(AssistantReplyValidator.clip(output.reply().trim(), MAX_REPLY_LENGTH));
        message.setFollowUps(followUps(output.followUps()));
        if (Boolean.TRUE.equals(output.offTopic())) {
            message.setOffTopic(true);
            return new Result(true, List.of(), message);
        }
        message.setIdeas(ideas(output.ideas(), candidates));

        List<String> errors = new ArrayList<>();
        message.setDraft(firstDraft(output.draft(), errors));
        if (!errors.isEmpty()) return new Result(false, errors, null);
        return new Result(true, List.of(), message);
    }

    /** The first draft, checked and cleaned; null when there is none, or when it adds to {@code errors}. */
    static AssistantThread.RecipeDraft firstDraft(List<RecipeCreatorReplyOutput.DraftOut> raw, List<String> errors) {
        RecipeCreatorReplyOutput.DraftOut first = raw == null ? null
                : raw.stream().filter(d -> d != null).findFirst().orElse(null);
        if (first == null) return null;
        AssistantThread.RecipeDraft draft = draft(first, errors);
        if (draft != null && RecipeDraftText.render(draft).length() > InputLimits.RECIPE_TEXT) {
            errors.add("the draft is too long: keep ingredients, steps and tips under "
                    + InputLimits.RECIPE_TEXT + " characters in total");
            return null;
        }
        return draft;
    }

    static List<AssistantThread.RecipeIdea> ideas(List<RecipeCreatorReplyOutput.IdeaOut> raw,
                                                         Map<Long, Candidate> candidates) {
        List<AssistantThread.RecipeIdea> out = new ArrayList<>();
        if (raw == null) return out;
        for (RecipeCreatorReplyOutput.IdeaOut idea : raw) {
            if (idea == null || !StringUtils.hasText(idea.title())) continue;
            String source = idea.source() == null ? "NEW" : idea.source().trim().toUpperCase(Locale.ROOT);
            if (!RecipeCreatorReplyOutput.IDEA_SOURCES.contains(source)) source = "NEW";
            Candidate candidate = idea.recipeId() == null || candidates == null ? null : candidates.get(idea.recipeId());
            Long recipeId = null;
            String recipeName = null;
            if ("EXISTING".equals(source)) {
                if (candidate == null) {
                    source = "CLASSIC";
                } else {
                    recipeId = candidate.id();
                    recipeName = candidate.name();
                }
            }
            out.add(new AssistantThread.RecipeIdea("i" + (out.size() + 1), clip(idea.title(), MAX_FIELD_LENGTH),
                    clipOrNull(idea.summary(), MAX_FIELD_LENGTH), clipOrNull(idea.whyItFits(), MAX_FIELD_LENGTH),
                    source, recipeId, recipeName));
            if (out.size() == MAX_IDEAS) break;
        }
        return out;
    }

    private static AssistantThread.RecipeDraft draft(RecipeCreatorReplyOutput.DraftOut raw, List<String> errors) {
        if (!StringUtils.hasText(raw.title())) errors.add("the draft needs a \"title\"");
        List<AssistantThread.DraftIngredient> ingredients = new ArrayList<>();
        if (raw.ingredients() != null) {
            for (RecipeCreatorReplyOutput.IngredientOut i : raw.ingredients()) {
                if (i == null || !StringUtils.hasText(i.name())) continue;
                ingredients.add(new AssistantThread.DraftIngredient(clip(i.name(), MAX_INGREDIENT_FIELD),
                        clipOrNull(i.quantity(), MAX_INGREDIENT_FIELD), clipOrNull(i.unit(), MAX_INGREDIENT_FIELD),
                        clipOrNull(i.note(), MAX_INGREDIENT_FIELD)));
            }
        }
        List<String> steps = texts(raw.steps(), MAX_STEP_LENGTH, Integer.MAX_VALUE);
        if (ingredients.isEmpty()) errors.add("the draft needs at least one ingredient");
        if (steps.isEmpty()) errors.add("the draft needs at least one step");
        if (ingredients.size() > MAX_INGREDIENTS) errors.add("the draft has more than " + MAX_INGREDIENTS + " ingredients");
        if (steps.size() > MAX_STEPS) errors.add("the draft has more than " + MAX_STEPS + " steps");
        if (!errors.isEmpty()) return null;
        return new AssistantThread.RecipeDraft(
                clip(raw.title(), InputLimits.NAME),
                clipOrNull(raw.description(), MAX_FIELD_LENGTH),
                positiveOrNull(raw.servings(), 100),
                positiveOrNull(raw.totalMinutes(), 7 * 24 * 60),
                ingredients, steps, texts(raw.tips(), MAX_FIELD_LENGTH, MAX_TIPS));
    }

    private static List<String> texts(List<String> raw, int maxLength, int maxItems) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String s : raw) {
            if (!StringUtils.hasText(s)) continue;
            out.add(clip(s, maxLength));
            if (out.size() == maxItems) break;
        }
        return out;
    }

    private static List<String> followUps(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String f : raw) {
            if (!StringUtils.hasText(f)) continue;
            String text = f.trim();
            if (text.length() > 120 || out.contains(text)) continue;
            out.add(text);
            if (out.size() == MAX_FOLLOW_UPS) break;
        }
        return out;
    }

    private static Integer positiveOrNull(Integer value, int max) {
        return value == null || value <= 0 || value > max ? null : value;
    }

    private static String clip(String value, int max) {
        return AssistantReplyValidator.clip(value.trim(), max);
    }

    private static String clipOrNull(String value, int max) {
        return StringUtils.hasText(value) ? clip(value, max) : null;
    }
}
