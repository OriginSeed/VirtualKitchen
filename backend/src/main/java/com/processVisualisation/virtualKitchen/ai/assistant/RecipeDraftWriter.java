package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.ai.platform.config.AiGenerationParamsProperties;
import com.processVisualisation.virtualKitchen.ai.platform.dispatch.AiClientResolver;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestQueueService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.response.AiJsonResponseSupport;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionOutcome;
import com.processVisualisation.virtualKitchen.ai.provider.AiClient;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiRequest;
import com.processVisualisation.virtualKitchen.ai.provider.dto.AiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

/**
 * Writes a whole recipe from a request that names the dish, without a chat: the recipe creator's prompt and checks,
 * but no health profile, no other recipes and no conversation, so the result suits everybody.
 */
@Service
public class RecipeDraftWriter {

    public static final String CONTEXT = "recipe-draft";
    static final String OPERATION = "RECIPE_DRAFT";

    private static final Logger log = LoggerFactory.getLogger(RecipeDraftWriter.class);

    private record Attempt(AssistantThread.RecipeDraft draft, String problem) {
    }

    private final RecipeCreatorPromptBuilder prompts;
    private final AiRequestQueueService queue;
    private final AiClientResolver clientResolver;
    private final AiJsonResponseSupport responseSupport;
    private final AiGenerationParamsProperties generationParams;

    public RecipeDraftWriter(RecipeCreatorPromptBuilder prompts, AiRequestQueueService queue, AiClientResolver clientResolver,
                             AiJsonResponseSupport responseSupport, AiGenerationParamsProperties generationParams) {
        this.prompts = prompts;
        this.queue = queue;
        this.clientResolver = clientResolver;
        this.responseSupport = responseSupport;
        this.generationParams = generationParams;
    }

    /**
     * @param request       what to write, naming the dish
     * @param requestId     a new id for this request (its idempotency key)
     * @param correlationId what the AI request is recorded under
     * @throws AssistantReplyException when the model gave no usable recipe, even when asked again
     */
    public AssistantThread.RecipeDraft write(Long userId, String request, String requestId, String correlationId) {
        String prompt = prompts.userPrompt(null, List.of(), null, null, List.of(), request);
        return queue.executeBounded(userId, AiCapability.TEXT_TO_TEXT, null, requestId, CONTEXT, correlationId,
                selection -> run(selection, prompt, request)).value();
    }

    private AssistantThread.RecipeDraft run(ModelSelectionOutcome selection, String prompt, String request) {
        AiClient client = clientResolver.resolveTextClient(selection.model());
        String modelId = selection.model().getProviderModelId();
        Attempt first = attempt(client, modelId, OPERATION, prompt, request);
        if (first.draft() != null) return first.draft();

        log.warn("event=recipe_draft_invalid attempt=1 willRetry=true");
        Attempt second = attempt(client, modelId, OPERATION + "_RETRY", prompt
                + "\n\n## Your previous answer could not be used\nProblem: " + first.problem()
                + "\nAnswer again with one valid JSON object that follows the format.", request);
        if (second.draft() != null) return second.draft();

        log.warn("event=recipe_draft_invalid attempt=2 willRetry=false");
        throw new AssistantReplyException("AI wrote no usable recipe for this dish.");
    }

    private Attempt attempt(AiClient client, String modelId, String operation, String prompt, String request) {
        AiGenerationParamsProperties.Call params = generationParams.getRecipeCreator();
        long start = System.nanoTime();
        AiResponse response = client.chat(AiRequest.builder()
                .model(modelId)
                .systemPrompt(prompts.systemPrompt())
                .cacheSystemPrompt(true)
                .userPrompt(prompt)
                .temperature(params.getTemperature())
                .maxTokens(params.getMaxTokens())
                .responseFormat("json_object")
                .responseSchema(RecipeCreatorReplyOutput.jsonSchema())
                .responseSchemaName(RecipeCreatorReplyOutput.SCHEMA_NAME)
                .operation(operation)
                .build());
        long durationMs = (System.nanoTime() - start) / 1_000_000L;
        Attempt attempt = read(response == null ? null : response.getContent());
        responseSupport.persistAIResponse(CONTEXT, request, response, attempt.draft() != null, durationMs,
                attempt.problem() == null ? List.of() : List.of(attempt.problem()));
        return attempt;
    }

    private Attempt read(String content) {
        if (!StringUtils.hasText(content)) return new Attempt(null, "AI response content is empty");
        try {
            RecipeCreatorReplyValidator.Result result = RecipeCreatorReplyValidator.validate(
                    responseSupport.readValue(content, RecipeCreatorReplyOutput.class), Map.of());
            if (!result.valid()) return new Attempt(null, String.join("; ", result.errors()));
            AssistantThread.RecipeDraft draft = result.message().getDraft();
            return draft != null ? new Attempt(draft, null)
                    : new Attempt(null, "\"draft\" must hold the whole recipe, with ingredients and steps");
        } catch (Exception e) {
            return new Attempt(null, "Invalid JSON: " + e.getMessage());
        }
    }
}
