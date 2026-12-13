package com.processVisualisation.virtualKitchen.ai.recipe.storyboard;

import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.RecipeStoryboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Makes sure every STEP of the recipe is accounted for by a storyboard: told by a panel, or listed as omitted.
 * <p>
 * A step that is in neither (the planner forgot it, or a reused plan predates it) is added to the panel of the
 * nearest step before it in the same process, else the one after it, so it shares that panel's image (cook mode holds
 * a shared panel's image across its steps). A step with no covered neighbour in its process (the plan skipped a whole
 * process) is listed as omitted with a reason, or, for a fresh plan, left for the caller to reject. Works on real
 * node ids, so it applies to a freshly validated plan and to a stored one.
 */
final class StoryboardCoverage {

    static final String UNCOVERED_REASON = "Not covered by the storyboard plan";

    private StoryboardCoverage() {
    }

    /**
     * @param repairs one line per step that was added to a panel or to the omitted steps
     * @param unplaced aliases of steps with no covered neighbour that were left alone ({@code omitIsolated} false)
     */
    record Gaps(List<String> repairs, List<String> unplaced) {
    }

    /**
     * Fills the gaps in place: {@code panels}' source step ids and {@code omitted} (which must be mutable) may grow.
     *
     * @param omitIsolated list a step with no covered neighbour in its process as omitted; when false it is only
     *                     reported in {@link Gaps#unplaced()}
     */
    static Gaps fillGaps(List<RecipeStoryboard.Panel> panels, List<RecipeStoryboard.OmittedStep> omitted,
                         StoryboardSource source, boolean omitIsolated) {
        List<String> repairs = new ArrayList<>();
        List<String> unplaced = new ArrayList<>();
        if (panels == null || panels.isEmpty() || source == null) {
            return new Gaps(repairs, unplaced);
        }
        Map<String, StoryboardSource.Node> byNodeId = new HashMap<>();
        source.nodes().values().forEach(node -> byNodeId.put(node.nodeId(), node));

        Map<String, RecipeStoryboard.Panel> panelOf = new HashMap<>();
        for (RecipeStoryboard.Panel panel : panels) {
            if (panel.getSourceStepIds() == null) panel.setSourceStepIds(new ArrayList<>());
            for (String id : panel.getSourceStepIds()) {
                StoryboardSource.Node node = byNodeId.get(id);
                if (node != null && node.step()) panelOf.putIfAbsent(id, panel);
            }
        }
        Set<String> omittedIds = new HashSet<>();
        omitted.forEach(step -> omittedIds.add(step.getStepId()));

        // Listing order (preparation first, each group in cooking order), so a run of missing steps chains onto
        // the panel of the step before the run.
        for (StoryboardSource.Node node : source.nodes().values()) {
            if (!node.step() || panelOf.containsKey(node.nodeId()) || omittedIds.contains(node.nodeId())) continue;
            StoryboardSource.Node previous = neighbour(node, source, panelOf, true);
            StoryboardSource.Node next = previous == null ? neighbour(node, source, panelOf, false) : null;
            StoryboardSource.Node beside = previous != null ? previous : next;
            if (beside == null && !omitIsolated) {
                unplaced.add(node.alias());
                continue;
            }
            if (beside == null) {
                RecipeStoryboard.OmittedStep step = new RecipeStoryboard.OmittedStep();
                step.setStepId(node.nodeId());
                step.setReason(UNCOVERED_REASON);
                omitted.add(step);
                omittedIds.add(node.nodeId());
                repairs.add("Step " + node.alias() + " is in no panel and not in omittedSteps; it was listed as omitted");
                continue;
            }
            RecipeStoryboard.Panel panel = panelOf.get(beside.nodeId());
            List<String> ids = new ArrayList<>(panel.getSourceStepIds());
            insertInOrder(ids, node, byNodeId);
            panel.setSourceStepIds(ids);
            panelOf.put(node.nodeId(), panel);
            repairs.add("Step " + node.alias() + " is in no panel and not in omittedSteps; it was added to panel "
                    + panel.getPanelId() + " with step " + beside.alias());
        }
        return new Gaps(repairs, unplaced);
    }

    /**
     * Whether a stored plan was made for this recipe's nodes: every step a panel or omission names still exists.
     * Two recipes can read the same (same source hash) with different node ids, e.g. after a step was deleted and
     * added again; a plan naming ids that are gone would leave the new steps without a panel.
     */
    static boolean namesOnlyCurrentSteps(List<RecipeStoryboard.Panel> panels, List<RecipeStoryboard.OmittedStep> omitted,
                                         StoryboardSource source) {
        Set<String> current = new HashSet<>();
        source.nodes().values().forEach(node -> current.add(node.nodeId()));
        for (RecipeStoryboard.Panel panel : panels == null ? List.<RecipeStoryboard.Panel>of() : panels) {
            for (String id : panel.getSourceStepIds() == null ? List.<String>of() : panel.getSourceStepIds()) {
                if (!current.contains(id)) return false;
            }
        }
        for (RecipeStoryboard.OmittedStep step : omitted == null ? List.<RecipeStoryboard.OmittedStep>of() : omitted) {
            if (!current.contains(step.getStepId())) return false;
        }
        return true;
    }

    /** The nearest covered step before ({@code before}) or after {@code node} in the same process and group. */
    private static StoryboardSource.Node neighbour(StoryboardSource.Node node, StoryboardSource source,
                                                   Map<String, RecipeStoryboard.Panel> panelOf, boolean before) {
        Comparator<StoryboardSource.Node> byOrder = Comparator.comparingInt(StoryboardSource.Node::order);
        return source.nodes().values().stream()
                .filter(other -> other.step() && panelOf.containsKey(other.nodeId()))
                .filter(other -> Objects.equals(other.group(), node.group())
                        && Objects.equals(other.processId(), node.processId()))
                .filter(other -> before ? other.order() < node.order() : other.order() > node.order())
                .max(before ? byOrder : byOrder.reversed())
                .orElse(null);
    }

    /** Inserts the step before the first listed node of its group that comes later in cooking order. */
    private static void insertInOrder(List<String> ids, StoryboardSource.Node node, Map<String, StoryboardSource.Node> byNodeId) {
        for (int i = 0; i < ids.size(); i++) {
            StoryboardSource.Node listed = byNodeId.get(ids.get(i));
            if (listed != null && Objects.equals(listed.group(), node.group()) && listed.order() > node.order()) {
                ids.add(i, node.nodeId());
                return;
            }
        }
        ids.add(node.nodeId());
    }
}
