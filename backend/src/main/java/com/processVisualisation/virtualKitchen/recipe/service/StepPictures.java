package com.processVisualisation.virtualKitchen.recipe.service;

import com.processVisualisation.virtualKitchen.recipe.model.Process.ProcessNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The picture of a step belongs to the server: only the AI jobs write one (or clear it), and a page can be open for
 * hours in another tab or on another device without knowing of it. So saving a recipe's steps never changes the
 * picture of a step that is already stored; a new step keeps the one it came with (a duplicated or imported step, or
 * one brought back by Undo).
 */
final class StepPictures {

    /** Where the AI jobs write a step's picture ({@code ProcessRepository.setStepVisualization}). */
    private static final List<String> SERVER_FIELDS = List.of("visualizationAssetId", "imagePrompt", "imageUrl");
    /** Where the editor keeps the same three once a step was edited. */
    private static final String EDITOR_FIELD = "visualization";

    private StepPictures() {
    }

    /** Gives every node of {@code incoming} that is also in {@code stored} (same id) the stored picture. */
    static void keepStored(List<ProcessNode> incoming, List<ProcessNode> stored) {
        if (incoming == null || stored == null) {
            return;
        }
        Map<String, ProcessNode> storedById = stored.stream()
                .filter(node -> node != null && node.getId() != null)
                .collect(Collectors.toMap(ProcessNode::getId, node -> node, (first, second) -> first));
        for (ProcessNode node : incoming) {
            ProcessNode existing = node == null ? null : storedById.get(node.getId());
            if (existing != null) {
                node.setData(withPictureOf(node.getData(), existing.getData()));
            }
        }
    }

    private static Map<String, Object> withPictureOf(Map<String, Object> data, Map<String, Object> stored) {
        Map<String, Object> result = new LinkedHashMap<>(data == null ? Map.of() : data);
        SERVER_FIELDS.forEach(result::remove);
        result.remove(EDITOR_FIELD);
        if (stored == null) {
            return result;
        }
        // Both shapes at once: the server wrote after the editor did, so its fields are the current ones.
        if (SERVER_FIELDS.stream().anyMatch(stored::containsKey)) {
            SERVER_FIELDS.stream().filter(stored::containsKey).forEach(field -> result.put(field, stored.get(field)));
        } else if (stored.containsKey(EDITOR_FIELD)) {
            result.put(EDITOR_FIELD, stored.get(EDITOR_FIELD));
        }
        return result;
    }
}
