package com.processVisualisation.virtualKitchen.ai.platform.routing;

/** Why {@link ModelSelectionService} routed a request to a fallback model, if it did. */
public enum FallbackReason {
    NONE,
    INSUFFICIENT_CREDITS,
    PREFERRED_MODEL_DISABLED,
    /** The level's active model's provider failed; the next model of the same level served it at the same price. */
    PROVIDER_FAILURE
}
