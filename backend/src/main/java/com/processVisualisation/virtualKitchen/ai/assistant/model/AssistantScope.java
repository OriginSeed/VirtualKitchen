package com.processVisualisation.virtualKitchen.ai.assistant.model;

/** What a recipe-assistant conversation is about. */
public enum AssistantScope {
    /** Every recipe the user can read: their own main versions and public ones. */
    GLOBAL,
    /** One recipe version the user has open. */
    RECIPE
}
