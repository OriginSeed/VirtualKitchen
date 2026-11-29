package com.processVisualisation.virtualKitchen.analytics.event;

import java.util.Map;
import java.util.Set;

/**
 * The product event vocabulary, {@code object.action}. Keep names stable: dashboards and funnels query them.
 */
public final class EventNames {

    private EventNames() {
    }

    public static final String USER_LOGGED_IN = "user.logged_in";

    /**
     * Server events recorded automatically when a request succeeds, keyed by the action name
     * {@code ActionContextInterceptor} gives the handler ({@code @LogAction} or {@code controllerNoun.method}).
     * {@code ProductEventRoutesTest} checks every key still matches a real handler.
     */
    public static final Map<String, String> SERVER_ROUTES = Map.ofEntries(
            // Recipes (RecipeTemplateController is @LogAction("recipe"))
            Map.entry("recipe.create", "recipe.created"),
            Map.entry("recipe.get", "recipe.viewed"),
            Map.entry("recipe.update", "recipe.updated"),
            Map.entry("recipe.updateVisibility", "recipe.visibility_changed"),
            Map.entry("recipe.copy", "recipe.copied"),
            Map.entry("recipe.delete", "recipe.deleted"),
            Map.entry("recipe.getGlobalRecipes", "discover.viewed"),
            Map.entry("recipeShare.createLink", "recipe.share_link_created"),
            Map.entry("recipeVersion.create", "recipe.version_created"),
            Map.entry("recipeVersion.setPrimary", "recipe.version_set_primary"),
            // AI assistant
            Map.entry("assistant.send", "assistant.message_sent"),
            Map.entry("assistant.applied", "assistant.suggestion_applied"),
            Map.entry("assistant.clear", "assistant.thread_cleared"),
            // AI recipe creation workflow (a funnel: estimated -> created -> approved | discarded)
            Map.entry("recipeAiWorkflow.estimate", "ai_workflow.estimated"),
            Map.entry("recipeAiWorkflow.create", "ai_workflow.created"),
            Map.entry("recipeAiWorkflow.approve", "ai_workflow.approved"),
            Map.entry("recipeAiWorkflow.retryTask", "ai_workflow.task_retried"),
            Map.entry("recipeAiWorkflow.discard", "ai_workflow.discarded"),
            // Recipe orders (a funnel: created -> confirmed -> reserved -> paid | cancelled)
            Map.entry("recipeOrder.create", "order.created"),
            Map.entry("recipeOrder.confirm", "order.confirmed"),
            Map.entry("recipeOrder.reserve", "order.reserved"),
            Map.entry("recipeOrder.pay", "order.paid"),
            Map.entry("recipeOrder.cancel", "order.cancelled"),
            Map.entry("order.createOrder", "pantry_order.placed"),
            // Profile
            Map.entry("healthProfile.update", "health_profile.saved"),
            // Feedback (FeedbackController is @LogAction("feedback"))
            Map.entry("feedback.create", "feedback.submitted"));

    /** Events the browser may send through {@code POST /api/v1/events}; anything else is dropped. */
    public static final Set<String> WEB_EVENTS = Set.of(
            "page.viewed",
            "cook_mode.started",
            "cook_mode.step_viewed",
            "cook_mode.completed",
            "cook_mode.exited",
            "narration.played",
            "walkthrough.opened",
            "assistant.opened",
            "recipe.create_started",
            "recipe.create_abandoned",
            "search.performed",
            "recipe.shared",
            "feedback.opened",
            "attribution.captured");

    /** Path variables copied into server event props. Ids only: never anything that could be personal data. */
    public static final Set<String> ID_PATH_VARIABLES = Set.of("id", "recipeId", "orderId", "workflowId", "task");
}
