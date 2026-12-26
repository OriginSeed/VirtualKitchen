package com.processVisualisation.virtualKitchen.ai.platform.preference;

import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityTierRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Reads and saves the user's own AI choices, and resolves what a user's request runs on when the caller names no
 * model.
 * <p>
 * With quality levels ({@link QualityTierRegistry}) users choose LOW / MEDIUM / HIGH per capability, and admins
 * decide which models serve each level. The order is:
 * <ol>
 *   <li>the current run's choice ({@link AiRunModels}): a level, or a model an admin picked for the run;</li>
 *   <li>the user's saved admin model override ({@link UserAiPreferences#getAdminModelKeys()});</li>
 *   <li>the user's saved level — a model key saved before levels existed reads as that model's level;</li>
 *   <li>the admin's default level for the capability.</li>
 * </ol>
 * A level whose models are all disabled moves to the next lower level that has one. A stale choice is ignored, never
 * an error. Without quality levels (tests constructed with the two-argument constructor) the previous per-model
 * behaviour applies unchanged.
 */
@Component
public class PreferredModelResolver {

    private final UserAiPreferencesRepository repository;
    private final AiModelRegistry registry;
    /** Null without quality levels: users then choose models, as before. */
    private final QualityTierRegistry tiers;

    public PreferredModelResolver(UserAiPreferencesRepository repository, AiModelRegistry registry) {
        this(repository, registry, null);
    }

    @Autowired
    public PreferredModelResolver(UserAiPreferencesRepository repository, AiModelRegistry registry,
                                  QualityTierRegistry tiers) {
        this.repository = repository;
        this.registry = registry;
        this.tiers = tiers;
    }

    /** The quality levels, or null when they don't apply. */
    public QualityTierRegistry tiers() {
        return tiers;
    }

    // ---- resolution -------------------------------------------------------------------------------------------

    /** The model a request of the user's runs on first (see {@link #resolveChoice}). */
    public ModelDefinition resolve(Long userId, AiCapability capability) {
        return resolveChoice(userId, capability).model();
    }

    /** What a request of the user's runs on, and its price, before any credit step-down. */
    public ResolvedChoice resolveChoice(Long userId, AiCapability capability) {
        return resolveChoice(() -> load(userId), capability);
    }

    private Optional<UserAiPreferences> load(Long userId) {
        return userId == null ? Optional.empty() : repository.findById(userId);
    }

    /** The user's saved choices, read once, for a caller that asks several things about them. */
    public Choices choicesOf(Long userId) {
        return new Choices(load(userId));
    }

    /** One user's saved choices as they were when read; each method answers like the resolver's method of that name. */
    public final class Choices {
        private final Optional<UserAiPreferences> prefs;

        private Choices(Optional<UserAiPreferences> prefs) {
            this.prefs = prefs;
        }

        public ResolvedChoice resolveChoice(AiCapability capability) {
            return PreferredModelResolver.this.resolveChoice(() -> prefs, capability);
        }

        public Map<String, String> saved() {
            return prefs.map(p -> mapOf(p.getModelKeys())).orElseGet(LinkedHashMap::new);
        }

        public Optional<QualityLevel> savedLevel(AiCapability capability) {
            return PreferredModelResolver.this.savedLevel(prefs, capability);
        }

        public Optional<ModelDefinition> savedAdminModel(AiCapability capability) {
            return PreferredModelResolver.this.savedAdminModel(prefs, capability);
        }

        public Optional<ModelDefinition> preferred(AiCapability capability) {
            return PreferredModelResolver.this.preferred(prefs, capability);
        }
    }

    private ResolvedChoice resolveChoice(Supplier<Optional<UserAiPreferences>> saved, AiCapability capability) {
        if (tiers == null) {
            return ResolvedChoice.direct(legacyResolve(saved, capability));
        }
        Optional<String> run = AiRunModels.keyFor(capability);
        if (run.isPresent()) {
            Optional<QualityLevel> level = QualityLevel.parse(run.get());
            if (level.isPresent()) {
                return atLevel(capability, level.get());
            }
            Optional<ModelDefinition> model = directModel(run.get(), capability);
            if (model.isPresent()) {
                return ResolvedChoice.direct(model.get());
            }
        }
        Optional<UserAiPreferences> prefs = saved.get();
        Optional<ModelDefinition> adminOverride = savedAdminModel(prefs, capability);
        if (adminOverride.isPresent()) {
            return ResolvedChoice.direct(adminOverride.get());
        }
        return atLevel(capability, savedLevel(prefs, capability).orElseGet(() -> tiers.defaultLevel(capability)));
    }

    /**
     * {@code level}'s models and price; when every model of it is disabled, the nearest lower level that has one,
     * then the nearest higher one, and as a last resort the capability's default model at its own price.
     */
    public ResolvedChoice atLevel(AiCapability capability, QualityLevel level) {
        for (QualityLevel candidate = level; candidate != null; candidate = candidate.lower().orElse(null)) {
            List<ModelDefinition> chain = tiers.chainFor(capability, candidate);
            if (!chain.isEmpty()) {
                return new ResolvedChoice(chain.get(0), candidate, tiers.costFor(capability, candidate), chain);
            }
        }
        for (QualityLevel candidate : QualityLevel.values()) {
            if (candidate.ordinal() > level.ordinal()) {
                List<ModelDefinition> chain = tiers.chainFor(capability, candidate);
                if (!chain.isEmpty()) {
                    return new ResolvedChoice(chain.get(0), candidate, tiers.costFor(capability, candidate), chain);
                }
            }
        }
        return ResolvedChoice.direct(registry.defaultFor(capability));
    }

    /** The user's saved level for {@code capability}, if they chose one (a legacy model key reads as its level). */
    public Optional<QualityLevel> savedLevel(Long userId, AiCapability capability) {
        return tiers == null ? Optional.empty() : savedLevel(load(userId), capability);
    }

    private Optional<QualityLevel> savedLevel(Optional<UserAiPreferences> prefs, AiCapability capability) {
        if (tiers == null) {
            return Optional.empty();
        }
        return prefs.flatMap(p -> levelOfChoice(capability, mapOf(p.getModelKeys()).get(capability.name())));
    }

    /** An admin's saved model override for {@code capability} that is still usable. */
    public Optional<ModelDefinition> savedAdminModel(Long userId, AiCapability capability) {
        return savedAdminModel(load(userId), capability);
    }

    private Optional<ModelDefinition> savedAdminModel(Optional<UserAiPreferences> prefs, AiCapability capability) {
        return prefs.map(p -> mapOf(p.getAdminModelKeys()).get(capability.name()))
                .flatMap(key -> directModel(key, capability));
    }

    private Optional<QualityLevel> levelOfChoice(AiCapability capability, String choice) {
        if (choice == null || choice.isBlank()) {
            return Optional.empty();
        }
        Optional<QualityLevel> level = QualityLevel.parse(choice);
        return level.isPresent() ? level : tiers.levelOf(capability, choice);
    }

    /** A specific model an admin may run: it exists, is enabled and serves {@code capability}. */
    private Optional<ModelDefinition> directModel(String key, AiCapability capability) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        return registry.find(key)
                .filter(model -> model.getCapability() == capability)
                .filter(ModelDefinition::isEnabled);
    }

    // ---- legacy per-model choices (no quality levels) ---------------------------------------------------------

    /** The user's usable choice for {@code capability}, if they made one. */
    public Optional<ModelDefinition> preferred(Long userId, AiCapability capability) {
        return preferred(load(userId), capability);
    }

    private Optional<ModelDefinition> preferred(Optional<UserAiPreferences> prefs, AiCapability capability) {
        return prefs.map(p -> mapOf(p.getModelKeys()).get(capability.name()))
                .flatMap(key -> usable(key, capability));
    }

    private ModelDefinition legacyResolve(Supplier<Optional<UserAiPreferences>> saved, AiCapability capability) {
        return AiRunModels.keyFor(capability).flatMap(key -> usable(key, capability))
                .or(() -> preferred(saved.get(), capability))
                .orElseGet(() -> registry.defaultFor(capability));
    }

    // ---- run choices ------------------------------------------------------------------------------------------

    /**
     * Checks a run's choices (capability name to a level name or a model key) before the run starts, and returns them
     * without blank entries. With quality levels anyone may pick a level, and only admins a specific model.
     *
     * @throws IllegalArgumentException for an unknown capability or a model that can't serve it
     * @throws AuthException (403) when a non-admin names a specific model
     */
    public Map<String, String> validateRunChoices(Map<String, String> modelKeys) {
        Map<String, String> valid = new LinkedHashMap<>();
        if (modelKeys == null) {
            return valid;
        }
        modelKeys.forEach((capability, key) -> {
            if (key == null || key.isBlank()) {
                return;
            }
            AiCapability parsed = AiCapability.valueOf(capability);
            if (tiers != null) {
                if (QualityLevel.parse(key).isPresent()) {
                    valid.put(capability, key);
                    return;
                }
                requireAdminForModel();
                if (directModel(key, parsed).isEmpty()) {
                    throw new IllegalArgumentException("'" + key + "' is not an available " + capability + " model");
                }
                valid.put(capability, key);
                return;
            }
            if (usable(key, parsed).isEmpty()) {
                throw new IllegalArgumentException("'" + key + "' is not an available " + capability + " model");
            }
            valid.put(capability, key);
        });
        return valid;
    }

    private static void requireAdminForModel() {
        if (!CurrentUser.isAdmin()) {
            throw new AuthException("Choose a quality level; only admins can pick a specific model", HttpStatus.FORBIDDEN);
        }
    }

    // ---- saving -----------------------------------------------------------------------------------------------

    /** The user's saved choices as stored (possibly stale), keyed by capability name. */
    public Map<String, String> saved(Long userId) {
        return repository.findById(userId).map(p -> mapOf(p.getModelKeys())).orElseGet(LinkedHashMap::new);
    }

    /** Replaces the user's level for the given capabilities; a null level clears it (the default applies). */
    public synchronized void saveLevels(Long userId, Map<AiCapability, QualityLevel> levels) {
        UserAiPreferences prefs = loadOrCreate(userId);
        levels.forEach((capability, level) -> {
            if (level == null) {
                prefs.getModelKeys().remove(capability.name());
            } else {
                prefs.getModelKeys().put(capability.name(), level.name());
            }
        });
        prefs.setUpdatedAt(LocalDateTime.now());
        repository.save(prefs);
    }

    /**
     * Admins only: replaces the specific-model override for the given capabilities; a null or blank key clears it.
     *
     * @throws IllegalArgumentException if a model is unknown, disabled or of another capability
     */
    public synchronized void saveAdminModels(Long userId, Map<AiCapability, String> modelKeys) {
        UserAiPreferences prefs = loadOrCreate(userId);
        modelKeys.forEach((capability, key) -> {
            if (key == null || key.isBlank()) {
                prefs.getAdminModelKeys().remove(capability.name());
                return;
            }
            if (directModel(key, capability).isEmpty()) {
                throw new IllegalArgumentException("'" + key + "' is not an available " + capability + " model");
            }
            prefs.getAdminModelKeys().put(capability.name(), key);
        });
        prefs.setUpdatedAt(LocalDateTime.now());
        repository.save(prefs);
    }

    /**
     * Replaces the user's model choices for the given capabilities (per-model behaviour, without quality levels);
     * a null or blank key clears the choice.
     *
     * @throws IllegalArgumentException if a model is unknown, of another capability, disabled, or not offered to users
     */
    public synchronized Map<String, String> save(Long userId, Map<AiCapability, String> choices) {
        UserAiPreferences prefs = loadOrCreate(userId);
        for (Map.Entry<AiCapability, String> choice : choices.entrySet()) {
            String key = choice.getValue();
            if (key == null || key.isBlank()) {
                prefs.getModelKeys().remove(choice.getKey().name());
                continue;
            }
            if (usable(key, choice.getKey()).isEmpty()) {
                throw new IllegalArgumentException("'" + key + "' is not an available "
                        + choice.getKey() + " model");
            }
            prefs.getModelKeys().put(choice.getKey().name(), key);
        }
        prefs.setUpdatedAt(LocalDateTime.now());
        return repository.save(prefs).getModelKeys();
    }

    private UserAiPreferences loadOrCreate(Long userId) {
        UserAiPreferences prefs = repository.findById(userId).orElseGet(() -> {
            UserAiPreferences created = new UserAiPreferences();
            created.setUserId(userId);
            return created;
        });
        if (prefs.getModelKeys() == null) {
            prefs.setModelKeys(new LinkedHashMap<>());
        }
        if (prefs.getAdminModelKeys() == null) {
            prefs.setAdminModelKeys(new LinkedHashMap<>());
        }
        return prefs;
    }

    private static Map<String, String> mapOf(Map<String, String> map) {
        return map == null ? Map.of() : map;
    }

    /** Whether {@code key} is a model users may pick for {@code capability} right now. */
    public Optional<ModelDefinition> usable(String key, AiCapability capability) {
        return registry.find(key)
                .filter(model -> model.getCapability() == capability)
                .filter(ModelDefinition::isEnabled)
                .filter(ModelDefinition::isUserSelectable);
    }
}
