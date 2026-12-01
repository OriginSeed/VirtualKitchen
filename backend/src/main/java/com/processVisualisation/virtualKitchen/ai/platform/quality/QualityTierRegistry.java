package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * In-memory view of the quality levels: which models serve each capability's LOW / MEDIUM / HIGH, in which order,
 * and at what price. Starts from {@link QualityTierProperties}; {@code QualityTierService} replaces it with the
 * admin-managed levels from Mongo at startup and after every admin save.
 * <p>
 * Readers see one immutable snapshot; {@link #apply} validates a complete replacement before swapping it in.
 */
@Component
public class QualityTierRegistry {

    private static final Logger log = LoggerFactory.getLogger(QualityTierRegistry.class);

    static final int MIN_COST = 1;
    static final int MAX_COST = 20;
    static final int MAX_STEPS_PER_CHARGE = 20;

    private final AiModelRegistry models;
    private volatile Snapshot snapshot;

    public QualityTierRegistry(AiModelRegistry models, QualityTierProperties properties) {
        this.models = models;
        this.snapshot = snapshotOf(sanitize(seedTiers(properties)), seedSettings(properties));
    }

    // ---- reads ------------------------------------------------------------------------------------------------

    public Optional<QualityTier> tier(AiCapability capability, QualityLevel level) {
        return Optional.ofNullable(snapshot.tiers().get(QualityTier.idOf(capability, level))).map(QualityTier::copy);
    }

    /** Every level, capability by capability, LOW to HIGH. Copies. */
    public List<QualityTier> all() {
        return snapshot.tiers().values().stream().map(QualityTier::copy).toList();
    }

    public QualitySettings settings() {
        return snapshot.settings().copy();
    }

    /** Credits one request at {@code level} costs, or 0 when the level is not configured. */
    public int costFor(AiCapability capability, QualityLevel level) {
        QualityTier tier = snapshot.tiers().get(QualityTier.idOf(capability, level));
        return tier == null ? 0 : tier.getCreditCost();
    }

    /** The models a request at {@code level} tries, in order: the active one, then its fallbacks. Enabled only. */
    public List<ModelDefinition> chainFor(AiCapability capability, QualityLevel level) {
        QualityTier tier = snapshot.tiers().get(QualityTier.idOf(capability, level));
        if (tier == null) {
            return List.of();
        }
        List<ModelDefinition> chain = new ArrayList<>();
        for (String key : orderedKeys(tier)) {
            models.find(key).filter(ModelDefinition::isEnabled).filter(m -> m.getCapability() == capability)
                    .ifPresent(chain::add);
        }
        return chain;
    }

    /** The level {@code modelKey} belongs to, if an admin put it in one. */
    public Optional<QualityLevel> levelOf(AiCapability capability, String modelKey) {
        for (QualityLevel level : QualityLevel.values()) {
            QualityTier tier = snapshot.tiers().get(QualityTier.idOf(capability, level));
            if (tier != null && tier.getModelKeys().contains(modelKey)) {
                return Optional.of(level);
            }
        }
        return Optional.empty();
    }

    /** Whether any level of any capability uses {@code modelKey} (as a member, active model or fallback). */
    public Optional<QualityTier> usedBy(String modelKey) {
        return snapshot.tiers().values().stream()
                .filter(tier -> tier.getModelKeys().contains(modelKey)
                        || modelKey.equals(tier.getActiveModelKey())
                        || tier.getFallbackModelKeys().contains(modelKey))
                .findFirst()
                .map(QualityTier::copy);
    }

    public QualityLevel defaultLevel(AiCapability capability) {
        QualityLevel level = snapshot.settings().getDefaultLevels().get(capability.name());
        return level != null ? level : QualityLevel.LOW;
    }

    /** Narration steps one speech charge covers; 0 = one charge for a whole recipe's narration. */
    public int speechStepsPerCharge() {
        return Math.max(0, snapshot.settings().getSpeechStepsPerCharge());
    }

    // ---- writes -----------------------------------------------------------------------------------------------

    /**
     * Replaces the live levels with {@code tiers} and {@code settings} after checking them.
     *
     * @return warnings that don't block the change (e.g. a higher level priced below a lower one)
     * @throws IllegalArgumentException if the result is inconsistent; the live levels are left unchanged
     */
    public List<String> apply(Collection<QualityTier> tiers, QualitySettings settings) {
        return apply(tiers, settings, null);
    }

    /**
     * {@link #apply(Collection, QualitySettings)}, checking that the active model is enabled only for the level
     * {@code editedTierId} (null = none): a model disabled elsewhere must not block editing other levels.
     */
    public List<String> apply(Collection<QualityTier> tiers, QualitySettings settings, String editedTierId) {
        List<String> warnings = validate(tiers, settings, editedTierId);
        this.snapshot = snapshotOf(tiers, settings);
        return warnings;
    }

    /**
     * Loads stored levels without failing startup: models that no longer exist are dropped (and logged), and an
     * active model that went missing is replaced by the next member.
     */
    public void load(Collection<QualityTier> tiers, QualitySettings settings) {
        this.snapshot = snapshotOf(sanitize(tiers), settings);
    }

    /**
     * Checks a complete set of levels.
     *
     * @return non-blocking warnings
     * @throws IllegalArgumentException for the first blocking problem
     */
    public List<String> validate(Collection<QualityTier> tiers, QualitySettings settings) {
        return validate(tiers, settings, null);
    }

    /**
     * @param editedTierId the level being edited: only its active model must be enabled (whether a model is enabled
     *                     is live state that admins change elsewhere); null checks no level's
     */
    public List<String> validate(Collection<QualityTier> tiers, QualitySettings settings, String editedTierId) {
        List<String> warnings = new ArrayList<>();
        Map<AiCapability, Map<String, QualityLevel>> owner = new HashMap<>();
        for (QualityTier tier : tiers) {
            String label = label(tier.getCapability(), tier.getLevel());
            if (tier.getCreditCost() < MIN_COST || tier.getCreditCost() > MAX_COST) {
                throw new IllegalArgumentException(label + ": credits must be " + MIN_COST + "–" + MAX_COST);
            }
            List<String> members = tier.getModelKeys() == null ? List.of() : tier.getModelKeys();
            if (members.isEmpty()) {
                throw new IllegalArgumentException(label + ": add at least one model");
            }
            if (new HashSet<>(members).size() != members.size()) {
                throw new IllegalArgumentException(label + ": a model is listed twice");
            }
            for (String key : members) {
                ModelDefinition model = models.find(key)
                        .orElseThrow(() -> new IllegalArgumentException(label + ": model '" + key + "' does not exist"));
                if (model.getCapability() != tier.getCapability()) {
                    throw new IllegalArgumentException(label + ": '" + key + "' is not a "
                            + tier.getCapability() + " model");
                }
                QualityLevel previous = owner.computeIfAbsent(tier.getCapability(), c -> new HashMap<>())
                        .putIfAbsent(key, tier.getLevel());
                if (previous != null) {
                    throw new IllegalArgumentException("'" + key + "' is in both " + previous + " and "
                            + tier.getLevel() + "; a model can be in one level only");
                }
            }
            if (tier.getActiveModelKey() == null || !members.contains(tier.getActiveModelKey())) {
                throw new IllegalArgumentException(label + ": the active model must be one of the level's models");
            }
            boolean edited = QualityTier.idOf(tier.getCapability(), tier.getLevel()).equals(editedTierId);
            if (edited && !models.find(tier.getActiveModelKey()).map(ModelDefinition::isEnabled).orElse(false)) {
                throw new IllegalArgumentException(label + ": the active model '" + tier.getActiveModelKey()
                        + "' is disabled");
            }
            List<String> fallbacks = tier.getFallbackModelKeys() == null ? List.of() : tier.getFallbackModelKeys();
            if (new HashSet<>(fallbacks).size() != fallbacks.size()) {
                throw new IllegalArgumentException(label + ": a fallback is listed twice");
            }
            for (String key : fallbacks) {
                if (!members.contains(key)) {
                    throw new IllegalArgumentException(label + ": fallback '" + key + "' must be one of the level's models");
                }
                if (key.equals(tier.getActiveModelKey())) {
                    throw new IllegalArgumentException(label + ": the active model can't also be its own fallback");
                }
            }
        }
        for (AiCapability capability : AiCapability.values()) {
            int previousCost = 0;
            for (QualityLevel level : QualityLevel.values()) {
                Optional<QualityTier> tier = tiers.stream()
                        .filter(t -> t.getCapability() == capability && t.getLevel() == level).findFirst();
                if (tier.isEmpty()) {
                    continue;
                }
                if (tier.get().getCreditCost() < previousCost) {
                    warnings.add(label(capability, level) + " costs less than the level below it");
                }
                previousCost = tier.get().getCreditCost();
            }
        }
        if (settings.getSpeechStepsPerCharge() < 0 || settings.getSpeechStepsPerCharge() > MAX_STEPS_PER_CHARGE) {
            throw new IllegalArgumentException("Narration steps per charge must be 0 (whole recipe) –"
                    + MAX_STEPS_PER_CHARGE);
        }
        return warnings;
    }

    // ---- seed -------------------------------------------------------------------------------------------------

    /** The levels {@link QualityTierProperties} describes: first model active, the rest its fallbacks. */
    public static List<QualityTier> seedTiers(QualityTierProperties properties) {
        List<QualityTier> tiers = new ArrayList<>();
        for (AiCapability capability : AiCapability.values()) {
            Map<QualityLevel, QualityTierProperties.Seed> levels = properties.getTiers().get(capability);
            if (levels == null) {
                continue;
            }
            for (QualityLevel level : QualityLevel.values()) {
                QualityTierProperties.Seed seed = levels.get(level);
                if (seed == null || seed.getModels().isEmpty()) {
                    continue;
                }
                QualityTier tier = new QualityTier();
                tier.setId(QualityTier.idOf(capability, level));
                tier.setCapability(capability);
                tier.setLevel(level);
                tier.setCreditCost(seed.getCreditCost());
                tier.setModelKeys(new ArrayList<>(seed.getModels()));
                tier.setActiveModelKey(seed.getModels().get(0));
                tier.setFallbackModelKeys(new ArrayList<>(seed.getModels().subList(1, seed.getModels().size())));
                tiers.add(tier);
            }
        }
        return tiers;
    }

    public static QualitySettings seedSettings(QualityTierProperties properties) {
        QualitySettings settings = new QualitySettings();
        properties.getDefaultLevel().forEach((capability, level) -> settings.getDefaultLevels().put(capability.name(), level));
        settings.setSpeechStepsPerCharge(properties.getSpeechStepsPerCharge());
        return settings;
    }

    // ---- internals --------------------------------------------------------------------------------------------

    private static List<String> orderedKeys(QualityTier tier) {
        Set<String> keys = new LinkedHashSet<>();
        if (tier.getActiveModelKey() != null) {
            keys.add(tier.getActiveModelKey());
        }
        keys.addAll(tier.getFallbackModelKeys());
        return List.copyOf(keys);
    }

    private List<QualityTier> sanitize(Collection<QualityTier> tiers) {
        List<QualityTier> clean = new ArrayList<>();
        Map<AiCapability, Set<String>> taken = new HashMap<>();
        for (QualityTier stored : tiers) {
            if (stored.getCapability() == null || stored.getLevel() == null) {
                continue;
            }
            QualityTier tier = stored.copy();
            tier.setId(QualityTier.idOf(tier.getCapability(), tier.getLevel()));
            Set<String> owned = taken.computeIfAbsent(tier.getCapability(), c -> new HashSet<>());
            List<String> members = new ArrayList<>();
            for (String key : tier.getModelKeys()) {
                boolean known = models.find(key).filter(m -> m.getCapability() == tier.getCapability()).isPresent();
                if (!known) {
                    log.warn("event=ai_quality_tier_model_dropped tier={} modelKey={} reason=unknown_model", tier.getId(), key);
                } else if (owned.add(key)) {
                    members.add(key);
                }
            }
            tier.setModelKeys(members);
            tier.setFallbackModelKeys(new ArrayList<>(tier.getFallbackModelKeys().stream()
                    .filter(members::contains).distinct().toList()));
            if (!members.contains(tier.getActiveModelKey())) {
                tier.setActiveModelKey(members.isEmpty() ? null : members.get(0));
                tier.getFallbackModelKeys().remove(tier.getActiveModelKey());
            }
            tier.setCreditCost(Math.max(MIN_COST, Math.min(MAX_COST, tier.getCreditCost())));
            clean.add(tier);
        }
        return clean;
    }

    private static Snapshot snapshotOf(Collection<QualityTier> tiers, QualitySettings settings) {
        Map<String, QualityTier> byId = new LinkedHashMap<>();
        for (AiCapability capability : AiCapability.values()) {
            for (QualityLevel level : QualityLevel.values()) {
                tiers.stream().filter(t -> t.getCapability() == capability && t.getLevel() == level).findFirst()
                        .ifPresent(t -> {
                            QualityTier copy = t.copy();
                            copy.setId(QualityTier.idOf(capability, level));
                            byId.put(copy.getId(), copy);
                        });
            }
        }
        return new Snapshot(Collections.unmodifiableMap(byId), settings.copy());
    }

    static String label(AiCapability capability, QualityLevel level) {
        String name = switch (capability) {
            case TEXT_TO_TEXT -> "Text";
            case TEXT_TO_IMAGE -> "Image";
            case TEXT_TO_SPEECH -> "Speech";
        };
        return name + " " + level.name().charAt(0) + level.name().substring(1).toLowerCase();
    }

    private record Snapshot(Map<String, QualityTier> tiers, QualitySettings settings) {
    }
}
