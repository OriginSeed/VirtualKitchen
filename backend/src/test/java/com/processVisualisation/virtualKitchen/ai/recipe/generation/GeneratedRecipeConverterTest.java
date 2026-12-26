package com.processVisualisation.virtualKitchen.ai.recipe.generation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.GeneratedRecipeConverter.Converted;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.GeneratedRecipeConverter.Flow;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.GeneratedRecipeProcessDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.GeneratedRecipeStepDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationResultDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.vocabulary.RecipeStepVocabularyProvider;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessNodeDTO;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs the conversion cases shared with the frontend's tests/generatedRecipeConverter.test.ts. */
class GeneratedRecipeConverterTest {

    private static final long MAIN_ID = -1;
    private static final long PREPARATION_ID = -2;

    private final ObjectMapper json = new ObjectMapper();
    private final GeneratedRecipeConverter converter = new GeneratedRecipeConverter(new RecipeStepVocabularyProvider());

    @TestFactory
    Stream<DynamicTest> sharedCases() throws Exception {
        JsonNode cases;
        try (InputStream file = getClass().getResourceAsStream("/generation/generated-recipe-cases.json")) {
            cases = json.readTree(file);
        }
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode testCase : cases) {
            tests.add(DynamicTest.dynamicTest(testCase.path("name").asText(), () -> {
                RecipeProcessGenerationResultDTO result = json.treeToValue(testCase.path("result"), RecipeProcessGenerationResultDTO.class);
                assertEquals(testCase.path("expected"), comparable(converter.convert(result, PREPARATION_ID)));
            }));
        }
        assertTrue(tests.size() >= 5);
        return tests.stream();
    }

    @Test
    void placesNoTwoStepsOnTopOfEachOther() {
        List<GeneratedRecipeStepDTO> steps = IntStream.range(0, 4).mapToObj(i -> new GeneratedRecipeStepDTO()).toList();
        RecipeProcessGenerationResultDTO result = new RecipeProcessGenerationResultDTO();
        result.setMainProcess(new GeneratedRecipeProcessDTO(null, "Main", steps));
        result.setSubprocesses(List.of(new GeneratedRecipeProcessDTO("a", "A", steps), new GeneratedRecipeProcessDTO("b", "B", steps)));

        Converted converted = converter.convert(result, PREPARATION_ID);

        for (Flow flow : List.of(converted.main(), converted.preparation())) {
            Set<Object> positions = new HashSet<>();
            for (ProcessNodeDTO node : flow.nodes()) assertTrue(positions.add(node.getPosition()));
        }
    }

    private JsonNode comparable(Converted converted) throws Exception {
        ObjectNode all = json.createObjectNode();
        ArrayNode processes = all.putArray("processes");
        processes.add(process(MAIN_ID, "MAIN", converted.mainName(), converted.main()));
        if (converted.preparation() != null) {
            processes.add(process(PREPARATION_ID, "SUBPROCESS", "Preparation", converted.preparation()));
        }
        all.set("problems", json.valueToTree(converted.problems()));

        String text = json.writeValueAsString(all);
        text = withAliases(text, converted.main(), "main");
        if (converted.preparation() != null) text = withAliases(text, converted.preparation(), "prep");
        return json.readTree(text);
    }

    /** Without the drawing, and without the fields that are null (the frontend leaves those out). */
    private ObjectNode process(long id, String type, String name, Flow flow) {
        ObjectMapper withoutNulls = json.copy().setSerializationInclusion(JsonInclude.Include.NON_NULL);
        ObjectNode process = json.createObjectNode();
        process.put("id", id).put("type", type).put("name", name);
        ArrayNode nodes = process.putArray("nodes");
        flow.nodes().forEach(node -> {
            ObjectNode tree = withoutNulls.valueToTree(node);
            tree.remove(List.of("position", "width", "height", "measured"));
            tree.set("data", json.valueToTree(node.getData()));
            nodes.add(tree);
        });
        ArrayNode edges = process.putArray("edges");
        flow.edges().forEach(edge -> {
            ObjectNode tree = withoutNulls.valueToTree(edge);
            tree.remove("id");
            edges.add(tree);
        });
        return process;
    }

    private static String withAliases(String text, Flow flow, String prefix) {
        String aliased = text;
        for (int i = 0; i < flow.nodes().size(); i++) {
            aliased = aliased.replace(flow.nodes().get(i).getId(), prefix + (i + 1));
        }
        return aliased;
    }
}
