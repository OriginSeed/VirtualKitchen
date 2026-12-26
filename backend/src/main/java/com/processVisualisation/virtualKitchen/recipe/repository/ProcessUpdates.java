package com.processVisualisation.virtualKitchen.recipe.repository;

import com.processVisualisation.virtualKitchen.recipe.model.Process;

/** Changes to a stored process that must not overwrite what a picture job writes at the same time. */
public interface ProcessUpdates {

    /**
     * Replaces the name, description, nodes, edges and viewport of an existing process, but only if no picture was
     * written onto its steps since {@code process} was read (its {@code picturesVersion} is still the stored one).
     * Never creates a process.
     *
     * @return false when a picture arrived in between, or the process no longer exists: nothing was written
     */
    boolean saveContent(Process process);
}
