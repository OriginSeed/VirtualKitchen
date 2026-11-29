package com.processVisualisation.virtualKitchen.ai.platform.credit;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import org.slf4j.MDC;

import java.util.Optional;

/**
 * Marks the AI requests of one capability as already paid for by an open {@link CreditBundle}. Carried in the MDC
 * like {@code AiRunModels}, so it reaches pooled workers ({@code TaskPool} copies the submitter's MDC); while it is
 * set, {@code ModelSelectionService} reserves nothing per request.
 */
public final class CreditBundleScope {

    static final String MDC_PREFIX = "aiCreditBundle.";

    private CreditBundleScope() {
    }

    /** The open bundle paying for {@code capability}'s requests in this scope, if any. */
    public static Optional<String> current(AiCapability capability) {
        String id = MDC.get(MDC_PREFIX + capability.name());
        return id == null || id.isBlank() ? Optional.empty() : Optional.of(id);
    }

    /** Puts {@code bundleId} in scope for {@code capability} until closed; null opens an empty scope. */
    public static Scope open(AiCapability capability, String bundleId) {
        String key = MDC_PREFIX + capability.name();
        String previous = MDC.get(key);
        if (bundleId == null) {
            return () -> { };
        }
        MDC.put(key, bundleId);
        return () -> {
            if (previous == null) {
                MDC.remove(key);
            } else {
                MDC.put(key, previous);
            }
        };
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
