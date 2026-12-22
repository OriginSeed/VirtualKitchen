package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.context.RecipeCatalogDigestService.Candidate;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantScope;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Checks and cleans a model reply. Errors (worth a retry): an empty reply, and in a recipe thread an unusable draft.
 * Everything else is repaired: suggestions, ideas and drafts outside a recipe thread are dropped, recipe references
 * outside the recipes the model was shown are dropped (so it can never link a recipe the user can't read or one it
 * made up), and lists are capped. Suggestions edit the open recipe, so a reply about a different dish has none; an
 * off-topic reply has only its text.
 */
final class AssistantReplyValidator {

    static final int MAX_SUGGESTIONS = 6;
    static final int MAX_RECIPE_REFS = 8;
    static final int MAX_FOLLOW_UPS = 3;
    static final int MAX_REPLY_LENGTH = 6000;
    static final int MAX_FIELD_LENGTH = 300;

    private AssistantReplyValidator() {
    }

    record Result(boolean valid, List<String> errors, AssistantThread.Message message) {
    }

    static Result validate(AssistantReplyOutput output, AssistantScope scope, Map<Long, Candidate> candidates) {
        if (output == null || !StringUtils.hasText(output.reply())) {
            return new Result(false, List.of("\"reply\" must be a non-empty string"), null);
        }
        AssistantThread.Message message = new AssistantThread.Message();
        message.setRole(AssistantThread.Role.ASSISTANT);
        message.setText(clip(output.reply().trim(), MAX_REPLY_LENGTH));
        if (scope == AssistantScope.RECIPE) {
            String topic = output.topic() == null ? "" : output.topic().trim().toUpperCase(Locale.ROOT);
            if (AssistantReplyOutput.OFF_TOPIC.equals(topic)) {
                message.setOffTopic(true);
                return new Result(true, List.of(), message);
            }
            List<String> errors = new ArrayList<>();
            message.setDraft(RecipeCreatorReplyValidator.firstDraft(output.draft(), errors));
            if (!errors.isEmpty()) return new Result(false, errors, null);
            // A whole recipe is the answer on its own: ideas or suggestions next to it would compete with it.
            if (message.getDraft() == null) {
                message.setIdeas(RecipeCreatorReplyValidator.ideas(output.ideas(), Map.of()));
            }
            if (AssistantReplyOutput.DIFFERENT_DISH.equals(topic)) {
                message.setDifferentDish(true);
            } else if (message.getDraft() == null && message.getIdeas().isEmpty()) {
                message.setSuggestions(suggestions(output.suggestions()));
            }
        } else {
            message.setRecipeRefs(recipeRefs(output.recipeRefs(), candidates));
        }
        message.setFollowUps(followUps(output.followUps()));
        return new Result(true, List.of(), message);
    }

    private static List<AssistantThread.Suggestion> suggestions(List<AssistantReplyOutput.SuggestionOut> raw) {
        List<AssistantThread.Suggestion> out = new ArrayList<>();
        if (raw == null) return out;
        for (AssistantReplyOutput.SuggestionOut s : raw) {
            if (s == null || !StringUtils.hasText(s.title())) continue;
            String kind = s.kind() == null ? "OTHER" : s.kind().trim().toUpperCase(Locale.ROOT);
            if (!AssistantReplyOutput.SUGGESTION_KINDS.contains(kind)) kind = "OTHER";
            out.add(new AssistantThread.Suggestion("s" + (out.size() + 1), clip(s.title().trim(), MAX_FIELD_LENGTH), kind,
                    clipOrNull(s.rationale()), clipOrNull(s.impact())));
            if (out.size() == MAX_SUGGESTIONS) break;
        }
        return out;
    }

    private static List<AssistantThread.RecipeRef> recipeRefs(List<AssistantReplyOutput.RecipeRefOut> raw,
                                                               Map<Long, Candidate> candidates) {
        List<AssistantThread.RecipeRef> out = new ArrayList<>();
        if (raw == null || candidates == null) return out;
        Set<Long> seen = new LinkedHashSet<>();
        for (AssistantReplyOutput.RecipeRefOut ref : raw) {
            if (ref == null || ref.recipeId() == null) continue;
            Candidate candidate = candidates.get(ref.recipeId());
            if (candidate == null || !seen.add(ref.recipeId())) continue;
            out.add(new AssistantThread.RecipeRef(candidate.id(), candidate.name(), candidate.mine(), clipOrNull(ref.reason())));
            if (out.size() == MAX_RECIPE_REFS) break;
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

    private static String clipOrNull(String value) {
        return StringUtils.hasText(value) ? clip(value.trim(), MAX_FIELD_LENGTH) : null;
    }

    static String clip(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1).trim() + "…";
    }
}
