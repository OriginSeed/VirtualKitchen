package com.processVisualisation.virtualKitchen.recipe.service;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Locks for changes to one recipe that take several database steps and must not run at the same time (there are no
 * transactions). They hold within this server; the updates themselves are written so that two servers doing the same
 * at once still leave a usable recipe.
 */
final class RecipeLocks {

    private static final ConcurrentHashMap<Long, Object> GROUPS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, Object> STEPS = new ConcurrentHashMap<>();

    private RecipeLocks() {
    }

    /** For what a recipe's versions share: their numbers, the main version, the name and the visibility. */
    static Object forVersions(Long groupId) {
        return GROUPS.computeIfAbsent(groupId, id -> new Object());
    }

    /** For saving one recipe's steps. */
    static Object forSteps(Long recipeId) {
        return STEPS.computeIfAbsent(recipeId, id -> new Object());
    }
}
