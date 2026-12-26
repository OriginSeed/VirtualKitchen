package com.processVisualisation.virtualKitchen.ai.recipe;

import org.slf4j.MDC;

/**
 * Marks AI work as part of a bulk run (an admin's starter recipes): while a scope is open, the workflows and jobs
 * started on this thread record the run's id. {@link AiJobAdmission} then neither refuses them nor counts them
 * against users, and the app does not announce each of the recipes. Carried in the MDC, which {@code TaskPool} copies
 * onto its workers.
 */
public final class BulkAiRun {

    private static final String MDC_KEY = "bulkRunId";

    private BulkAiRun() {
    }

    /** The bulk run the current work belongs to, or null for a user's own work. */
    public static String current() {
        return MDC.get(MDC_KEY);
    }

    public static Scope open(String runId) {
        String previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, runId);
        return () -> {
            if (previous == null) MDC.remove(MDC_KEY);
            else MDC.put(MDC_KEY, previous);
        };
    }

    /** An open run; closing it never throws. */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
