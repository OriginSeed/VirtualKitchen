package com.processVisualisation.virtualKitchen.ai.recipe.workflow;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundle;
import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.VisualizationPromptBatchService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowEstimateDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.dto.RecipeAiWorkflowEstimateDTO.TaskEstimate;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Prices a task selection before anything runs, from the same model registry the queue charges
 * through: each capability's configured default model and its {@code creditCost} (0 for open-source
 * models, which never reserve credits). Fallbacks to a model with a different price, and validation
 * retries, are why every figure is a range.
 * <ul>
 *   <li>Recipe Process — one text call; its corrective retry runs under the same reservation, so it costs nothing
 *       extra.</li>
 *   <li>Step Visuals — one text call writing the image prompts of the whole recipe (one per
 *       {@link VisualizationPromptBatchService#MAX_TARGETS_PER_REQUEST} images), one image call per image, and
 *       one scene anchor image the first time a recipe is visualized.</li>
 *   <li>Voice Narration — one TTS call per step (the script itself is built without AI), billed per batch of
 *       {@code speechStepsPerCharge} steps at the user's speech level.</li>
 * </ul>
 */
@Component
public class RecipeAiWorkflowEstimator {


    private final AiModelRegistry modelRegistry;
    private final RecipeAiWorkflowProperties properties;
    /** Null when user model choices don't apply (tests): every figure then uses the default models. */
    private final PreferredModelResolver preferences;

    public RecipeAiWorkflowEstimator(AiModelRegistry modelRegistry, RecipeAiWorkflowProperties properties) {
        this(modelRegistry, properties, null);
    }

    /** Switches VISUALS between Visualize (the storyboard) and legacy step visuals; null in tests (legacy pricing). */
    private com.processVisualisation.virtualKitchen.ai.recipe.storyboard.StoryboardProperties storyboardProperties;

    @Autowired(required = false)
    void setStoryboardProperties(com.processVisualisation.virtualKitchen.ai.recipe.storyboard.StoryboardProperties storyboardProperties) {
        this.storyboardProperties = storyboardProperties;
    }

    private boolean visualsAsStoryboard() {
        return storyboardProperties != null && !storyboardProperties.isLegacyStepVisualsEnabled();
    }

    @Autowired
    public RecipeAiWorkflowEstimator(AiModelRegistry modelRegistry, RecipeAiWorkflowProperties properties,
                                     PreferredModelResolver preferences) {
        this.modelRegistry = modelRegistry;
        this.properties = properties;
        this.preferences = preferences;
    }

    /**
     * Step counts the downstream tasks will actually pay for. When the process hasn't been generated
     * yet the count is the configured range; otherwise it is the saved steps still missing an image
     * (resp. usable narration), since finished ones are reused without a provider call.
     */
    public record StepCounts(int minVisualSteps, int maxVisualSteps, int minNarrationSteps, int maxNarrationSteps, boolean known,
                             boolean sceneImageNeeded) {

        public static StepCounts exact(int visualSteps, int narrationSteps) {
            return exact(visualSteps, narrationSteps, false);
        }

        /** @param sceneImageNeeded the recipe has no scene anchor image yet, so visuals would generate one first */
        public static StepCounts exact(int visualSteps, int narrationSteps, boolean sceneImageNeeded) {
            return new StepCounts(visualSteps, visualSteps, narrationSteps, narrationSteps, true, sceneImageNeeded);
        }
    }

    /** The configured step range, for a selection that will generate a new process (which has no scene anchor yet). */
    public StepCounts assumedStepCounts() {
        int min = Math.max(0, properties.getEstimate().getMinSteps());
        int max = Math.max(min, properties.getEstimate().getMaxSteps());
        return new StepCounts(min, max, min, max, false, true);
    }

    public RecipeAiWorkflowEstimateDTO estimate(List<RecipeAiTaskType> tasks, StepCounts steps) {
        return estimate(null, tasks, steps);
    }

    /** Priced with the models {@code userId}'s requests will run on: their own choices, else the defaults. */
    public RecipeAiWorkflowEstimateDTO estimate(Long userId, List<RecipeAiTaskType> tasks, StepCounts steps) {
        int textCost = creditCost(userId, AiCapability.TEXT_TO_TEXT);
        List<TaskEstimate> estimates = new ArrayList<>();
        for (RecipeAiTaskType task : tasks) {
            estimates.add(switch (task) {
                case PROCESS -> TaskEstimate.builder()
                        .task(task)
                        .minCredits(textCost)
                        .maxCredits(textCost)
                        .basis("1 text request × " + credits(textCost) + " (a corrective retry costs nothing extra)")
                        .build();
                case VISUALS -> {
                    int imageCost = creditCost(userId, AiCapability.TEXT_TO_IMAGE);
                    if (visualsAsStoryboard()) {
                        // Visualize: one text call plans the panels, one writes the image prompt, one image is drawn.
                        // A FILL run on an unchanged recipe reuses its storyboard and costs nothing.
                        int full = steps.maxVisualSteps() > 0 ? 2 * textCost + imageCost : 0;
                        yield TaskEstimate.builder()
                                .task(task)
                                .minCredits(0)
                                .maxCredits(full)
                                .basis("2 × " + credits(textCost) + " (panels and image prompt) + 1 × " + credits(imageCost)
                                        + " (the storyboard image); nothing when the latest storyboard still fits")
                                .build();
                    }
                    int maxPromptRequests = promptRequests(steps.maxVisualSteps());
                    // The recipe's one scene anchor image, generated before its first step image.
                    int minScene = steps.sceneImageNeeded() && steps.minVisualSteps() > 0 ? imageCost : 0;
                    int maxScene = steps.sceneImageNeeded() && steps.maxVisualSteps() > 0 ? imageCost : 0;
                    yield TaskEstimate.builder()
                            .task(task)
                            .minCredits(promptRequests(steps.minVisualSteps()) * textCost + steps.minVisualSteps() * imageCost + minScene)
                            .maxCredits(maxPromptRequests * textCost + steps.maxVisualSteps() * imageCost + maxScene)
                            .basis(range(promptRequests(steps.minVisualSteps()), maxPromptRequests) + " × " + credits(textCost)
                                    + " (image prompts) + " + range(steps.minVisualSteps(), steps.maxVisualSteps())
                                    + " × " + credits(imageCost) + " (image)"
                                    + (maxScene > 0 ? " + " + credits(imageCost) + " (scene image)" : ""))
                            .build();
                }
                case NARRATION -> {
                    int unitCost = creditCost(userId, AiCapability.TEXT_TO_SPEECH);
                    int perCharge = speechStepsPerCharge(userId);
                    String basis = perCharge <= 0
                            ? credits(unitCost) + " for the whole recipe"
                            : perCharge == 1
                            ? range(steps.minNarrationSteps(), steps.maxNarrationSteps()) + " × " + credits(unitCost)
                            : range(steps.minNarrationSteps(), steps.maxNarrationSteps()) + ", " + credits(unitCost)
                                    + " per " + perCharge + " steps";
                    yield TaskEstimate.builder()
                            .task(task)
                            .minCredits(CreditBundle.creditsFor(steps.minNarrationSteps(), perCharge, unitCost))
                            .maxCredits(CreditBundle.creditsFor(steps.maxNarrationSteps(), perCharge, unitCost))
                            .basis(basis)
                            .build();
                }
            });
        }
        return RecipeAiWorkflowEstimateDTO.builder()
                .tasks(estimates)
                .minCredits(estimates.stream().mapToInt(TaskEstimate::getMinCredits).sum())
                .maxCredits(estimates.stream().mapToInt(TaskEstimate::getMaxCredits).sum())
                .approximate(true)
                .stepCountKnown(steps.known())
                .build();
    }

    /** Text calls the prompt batch makes for this many images: one per {@code MAX_TARGETS_PER_REQUEST}, none for none. */
    static int promptRequests(int images) {
        int perRequest = VisualizationPromptBatchService.MAX_TARGETS_PER_REQUEST;
        return images <= 0 ? 0 : (images + perRequest - 1) / perRequest;
    }

    /**
     * Credits one request costs with the model the user's request will run on (their own choice, else the
     * capability's default); 0 for open-source or unconfigured models.
     */
    int creditCost(Long userId, AiCapability capability) {
        try {
            if (preferences != null) {
                // A quality level's price, or a specific model's own price (0 for open-source).
                return Math.max(0, preferences.resolveChoice(userId, capability).creditCost());
            }
            ModelDefinition model = modelRegistry.defaultFor(capability);
            return model.getTier() == ModelTier.OPEN_SOURCE ? 0 : Math.max(0, model.getCreditCost());
        } catch (IllegalStateException e) {
            return 0; // no default configured: the request itself will fail, so there is nothing to price
        }
    }

    /**
     * Narration steps one speech charge covers: the admin's setting on a quality level, 1 (a charge per step) for a
     * specific model or without quality levels.
     */
    int speechStepsPerCharge(Long userId) {
        if (preferences == null || preferences.tiers() == null) {
            return 1;
        }
        try {
            return preferences.resolveChoice(userId, AiCapability.TEXT_TO_SPEECH).level() == null
                    ? 1 : preferences.tiers().speechStepsPerCharge();
        } catch (IllegalStateException e) {
            return 1;
        }
    }

    private static String range(int min, int max) {
        String count = min == max ? String.valueOf(min) : min + "–" + max;
        return count + (max == 1 ? " step" : " steps");
    }

    private static String credits(int amount) {
        return amount + (amount == 1 ? " credit" : " credits");
    }
}
