package com.processVisualisation.virtualKitchen.recipe.validation;

import com.processVisualisation.virtualKitchen.recipe.model.Process;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which of two steps of a process comes first. The connections decide it where they lead from one step to the other;
 * the order of the steps decides it where they don't: in a loop (each leads to the other) and while steps are still
 * unconnected. The frontend's stepOrder.ts applies the same rule.
 */
final class StepOrder {

    private final Map<String, Integer> nodeIndex = new HashMap<>();
    private final Map<String, Set<String>> successors = new HashMap<>();

    StepOrder(Process process) {
        for (Process.ProcessNode node : process.getNodes() == null ? List.<Process.ProcessNode>of() : process.getNodes()) {
            nodeIndex.putIfAbsent(node.getId(), nodeIndex.size());
        }
        for (Process.ProcessEdge edge : process.getEdges() == null ? List.<Process.ProcessEdge>of() : process.getEdges()) {
            successors.computeIfAbsent(edge.getSource(), id -> new HashSet<>()).add(edge.getTarget());
        }
    }

    boolean comesBefore(String firstId, String secondId) {
        boolean forward = reaches(firstId, secondId);
        boolean backward = reaches(secondId, firstId);
        if (forward != backward) {
            return forward;
        }
        return nodeIndex.getOrDefault(firstId, 0) < nodeIndex.getOrDefault(secondId, 0);
    }

    private boolean reaches(String from, String to) {
        Set<String> seen = new HashSet<>(Set.of(from));
        Deque<String> queue = new ArrayDeque<>(successors.getOrDefault(from, Set.of()));
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (current.equals(to)) {
                return true;
            }
            if (seen.add(current)) {
                queue.addAll(successors.getOrDefault(current, Set.of()));
            }
        }
        return false;
    }
}
