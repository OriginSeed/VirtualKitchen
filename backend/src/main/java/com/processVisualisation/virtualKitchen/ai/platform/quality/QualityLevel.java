package com.processVisualisation.virtualKitchen.ai.platform.quality;

import java.util.Optional;

/**
 * The quality a user picks per capability instead of a model. Which models make up each level, and what a level
 * costs, is decided by admins ({@link QualityTier}); users never see provider names. Named apart from
 * {@code ModelTier} (PAID / OPEN_SOURCE), which says whether a model costs anything at all.
 */
public enum QualityLevel {
    LOW, MEDIUM, HIGH;

    /** The next cheaper level, or empty for {@link #LOW}. */
    public Optional<QualityLevel> lower() {
        return ordinal() == 0 ? Optional.empty() : Optional.of(values()[ordinal() - 1]);
    }

    /**
     * Parses a choice value: level names are upper case ({@code "HIGH"}), registry model keys are lower case, so a
     * stored or requested choice is unambiguously one or the other.
     */
    public static Optional<QualityLevel> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        for (QualityLevel level : values()) {
            if (level.name().equals(value)) {
                return Optional.of(level);
            }
        }
        return Optional.empty();
    }
}
