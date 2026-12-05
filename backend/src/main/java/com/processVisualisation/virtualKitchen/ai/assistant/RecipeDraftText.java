package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * A recipe-creator draft as plain recipe text: what the client puts in the "create recipe with AI" box, and what the
 * creator prompt shows the model as the current draft. Keep in step with
 * {@code packages/core/src/recipe/creator/draftToCreateRecipe.ts}.
 */
public final class RecipeDraftText {

    private RecipeDraftText() {
    }

    public static String render(AssistantThread.RecipeDraft draft) {
        StringBuilder out = new StringBuilder();
        if (StringUtils.hasText(draft.description())) out.append(draft.description().trim()).append("\n\n");
        String meta = meta(draft);
        if (!meta.isEmpty()) out.append(meta).append("\n\n");
        out.append("Ingredients:\n");
        for (AssistantThread.DraftIngredient i : nonNull(draft.ingredients())) out.append("- ").append(ingredient(i)).append('\n');
        out.append("\nSteps:\n");
        List<String> steps = nonNull(draft.steps());
        for (int n = 0; n < steps.size(); n++) out.append(n + 1).append(". ").append(steps.get(n)).append('\n');
        List<String> tips = nonNull(draft.tips());
        if (!tips.isEmpty()) {
            out.append("\nTips:\n");
            for (String tip : tips) out.append("- ").append(tip).append('\n');
        }
        return out.toString().trim();
    }

    static String ingredient(AssistantThread.DraftIngredient i) {
        StringBuilder out = new StringBuilder();
        if (StringUtils.hasText(i.quantity())) out.append(i.quantity().trim()).append(' ');
        if (StringUtils.hasText(i.unit())) out.append(i.unit().trim()).append(' ');
        out.append(i.name().trim());
        if (StringUtils.hasText(i.note())) out.append(" (").append(i.note().trim()).append(')');
        return out.toString();
    }

    private static String meta(AssistantThread.RecipeDraft draft) {
        String serves = draft.servings() == null ? "" : "Serves " + draft.servings();
        String time = draft.totalMinutes() == null ? "" : "About " + draft.totalMinutes() + " minutes";
        if (serves.isEmpty()) return time;
        return time.isEmpty() ? serves : serves + " · " + time;
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list;
    }
}
