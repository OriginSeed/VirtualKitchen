package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.admin.config.RuntimeConfigService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admin management of the quality levels: seeds {@code ai_quality_tiers} from {@link QualityTierProperties} the first
 * time (insert-only, so admin edits are never overwritten), loads them into {@link QualityTierRegistry}, and saves
 * admin edits. Every edit is validated against the complete set of levels before anything is stored.
 */
@Service
public class QualityTierService {

    private static final Logger log = LoggerFactory.getLogger(QualityTierService.class);
    static final String AUDIT_SECTION = "models";

    private final QualityTierRepository tierRepository;
    private final QualitySettingsRepository settingsRepository;
    private final QualityTierRegistry registry;
    private final AiModelRegistry models;
    private final RuntimeConfigService configService;
    private final QualityTierProperties properties;
    /** False only after loading at startup failed; then it is tried again. */
    private volatile boolean loaded = true;

    public QualityTierService(QualityTierRepository tierRepository, QualitySettingsRepository settingsRepository,
                              QualityTierRegistry registry, AiModelRegistry models, RuntimeConfigService configService,
                              QualityTierProperties properties) {
        this.tierRepository = tierRepository;
        this.settingsRepository = settingsRepository;
        this.registry = registry;
        this.models = models;
        this.configService = configService;
        this.properties = properties;
    }

    /**
     * After the runtime config (and so admin-added models) is applied: seed if empty or when
     * {@code ai.quality.seed-version} was raised, then load.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(100)
    public synchronized void loadAtStartup() {
        loaded = false;
        try {
            int seedVersion = properties.getSeedVersion();
            QualitySettings stored = settingsRepository.findById(QualitySettings.GLOBAL).orElse(null);
            int storedVersion = stored == null || stored.getSeedVersion() == null ? 1 : stored.getSeedVersion();
            if (tierRepository.count() > 0 && stored != null && storedVersion < seedVersion) {
                reseed(storedVersion, seedVersion);
            } else {
                if (tierRepository.count() == 0) {
                    List<QualityTier> seeded = registry.all();
                    tierRepository.saveAll(seeded);
                    log.info("event=ai_quality_tiers_seeded count={}", seeded.size());
                }
                if (stored == null) {
                    QualitySettings settings = registry.settings();
                    settings.setSeedVersion(seedVersion);
                    settingsRepository.save(settings);
                }
            }
            reload();
            loaded = true;
        } catch (RuntimeException e) {
            log.warn("event=ai_quality_tiers_load_failed errorType={} error=\"{}\" using=configured_seed",
                    e.getClass().getSimpleName(), e.getMessage());
        }
    }

    /** Users would be charged the configured seed's prices for good if one failed read at startup were final. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void loadIfStartupFailed() {
        if (!loaded) {
            loadAtStartup();
        }
    }

    /** Replaces every stored level and the settings with the configured seed. */
    private void reseed(int fromVersion, int toVersion) {
        registry.load(QualityTierRegistry.seedTiers(properties), QualityTierRegistry.seedSettings(properties));
        List<QualityTier> seeded = registry.all();
        tierRepository.deleteAll();
        tierRepository.saveAll(seeded);
        QualitySettings settings = registry.settings();
        settings.setSeedVersion(toVersion);
        settings.setUpdatedAt(LocalDateTime.now());
        settingsRepository.save(settings);
        configService.audit(AUDIT_SECTION, "QUALITY_TIERS_RESEED", null,
                Map.of("seedVersion", String.valueOf(fromVersion)), Map.of("seedVersion", String.valueOf(toVersion)));
        log.info("event=ai_quality_tiers_reseeded fromVersion={} toVersion={} count={}",
                fromVersion, toVersion, seeded.size());
    }

    /** Loads the stored levels into the registry, dropping models that no longer exist. */
    public synchronized void reload() {
        QualitySettings settings = settingsRepository.findById(QualitySettings.GLOBAL).orElseGet(registry::settings);
        registry.load(tierRepository.findAll(), settings);
        log.info("event=ai_quality_tiers_loaded tiers={} speechStepsPerCharge={}",
                registry.all().size(), registry.speechStepsPerCharge());
    }

    public AdminView view() {
        return view(List.of());
    }

    /**
     * Replaces one level's price, models, active model and fallbacks.
     *
     * @throws IllegalArgumentException if the levels would become inconsistent; nothing is stored then
     */
    // The registry in memory is replaced as a whole, so changes run one at a time: two at once would drop one of them.
    public synchronized AdminView updateTier(AiCapability capability, QualityLevel level, TierRequest request, Long adminId) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String id = QualityTier.idOf(capability, level);
        QualityTier updated = new QualityTier();
        updated.setId(id);
        updated.setCapability(capability);
        updated.setLevel(level);
        updated.setCreditCost(request.creditCost() == null ? 0 : request.creditCost());
        updated.setModelKeys(clean(request.modelKeys()));
        updated.setActiveModelKey(blankToNull(request.activeModelKey()));
        updated.setFallbackModelKeys(clean(request.fallbackModelKeys()));
        updated.setUpdatedBy(adminId);
        updated.setUpdatedAt(LocalDateTime.now());

        List<QualityTier> candidate = new ArrayList<>();
        QualityTier before = null;
        for (QualityTier tier : registry.all()) {
            if (tier.getId().equals(id)) {
                before = tier;
            } else {
                candidate.add(tier);
            }
        }
        candidate.add(updated);
        QualitySettings settings = registry.settings();
        List<String> warnings = registry.validate(candidate, settings, id);

        tierRepository.save(updated);
        registry.apply(candidate, settings, id);
        configService.audit(AUDIT_SECTION, "QUALITY_TIER_EDIT", adminId, describe(before), describe(updated));
        log.info("event=ai_quality_tier_updated tier={} creditCost={} activeModelKey={} fallbacks={} models={} adminId={}",
                id, updated.getCreditCost(), updated.getActiveModelKey(), updated.getFallbackModelKeys(),
                updated.getModelKeys(), adminId);
        return view(warnings);
    }

    /**
     * Takes {@code modelKey} out of every level before the model is deleted. When it was a level's active model the
     * first remaining fallback (else member) takes over; a level left with no models is removed, so users' requests
     * at it step down to a lower level.
     *
     * @return the ids of the levels that changed or were removed
     */
    public synchronized List<String> detachModel(String modelKey, Long adminId) {
        List<QualityTier> candidate = new ArrayList<>();
        List<QualityTier> changed = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        for (QualityTier tier : registry.all()) {
            boolean uses = tier.getModelKeys().contains(modelKey) || modelKey.equals(tier.getActiveModelKey())
                    || tier.getFallbackModelKeys().contains(modelKey);
            if (!uses) {
                candidate.add(tier);
                continue;
            }
            tier.getModelKeys().remove(modelKey);
            tier.getFallbackModelKeys().remove(modelKey);
            if (modelKey.equals(tier.getActiveModelKey())) {
                String next = !tier.getFallbackModelKeys().isEmpty() ? tier.getFallbackModelKeys().get(0)
                        : tier.getModelKeys().isEmpty() ? null : tier.getModelKeys().get(0);
                tier.setActiveModelKey(next);
                tier.getFallbackModelKeys().remove(next);
            }
            tier.setUpdatedBy(adminId);
            tier.setUpdatedAt(LocalDateTime.now());
            if (tier.getModelKeys().isEmpty()) {
                removed.add(tier.getId());
            } else {
                candidate.add(tier);
                changed.add(tier);
            }
        }
        if (changed.isEmpty() && removed.isEmpty()) {
            return List.of();
        }
        QualitySettings settings = registry.settings();
        registry.validate(candidate, settings);
        tierRepository.saveAll(changed);
        tierRepository.deleteAllById(removed);
        registry.apply(candidate, settings);
        List<String> changedIds = changed.stream().map(QualityTier::getId).toList();
        configService.audit(AUDIT_SECTION, "QUALITY_TIER_MODEL_DETACH", adminId, Map.of("model", modelKey),
                Map.of("changedLevels", String.join(",", changedIds), "removedLevels", String.join(",", removed)));
        log.info("event=ai_quality_tier_model_detached modelKey={} changed={} removed={} adminId={}",
                modelKey, changedIds, removed, adminId);
        List<String> ids = new ArrayList<>(changedIds);
        ids.addAll(removed);
        return ids;
    }

    /** Replaces the default level per capability and the narration steps one speech charge covers. */
    public synchronized AdminView updateSettings(SettingsRequest request, Long adminId) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        QualitySettings before = registry.settings();
        QualitySettings updated = before.copy();
        if (request.defaultLevels() != null) {
            request.defaultLevels().forEach((capability, level) -> {
                if (level == null) {
                    throw new IllegalArgumentException("Choose a default level for " + capability);
                }
                updated.getDefaultLevels().put(capability.name(), level);
            });
        }
        if (request.speechStepsPerCharge() != null) {
            updated.setSpeechStepsPerCharge(request.speechStepsPerCharge());
        }
        updated.setUpdatedBy(adminId);
        updated.setUpdatedAt(LocalDateTime.now());

        List<QualityTier> tiers = registry.all();
        List<String> warnings = registry.validate(tiers, updated);
        settingsRepository.save(updated);
        registry.apply(tiers, updated);
        configService.audit(AUDIT_SECTION, "QUALITY_SETTINGS_EDIT", adminId, describe(before), describe(updated));
        log.info("event=ai_quality_settings_updated defaults={} speechStepsPerCharge={} adminId={}",
                updated.getDefaultLevels(), updated.getSpeechStepsPerCharge(), adminId);
        return view(warnings);
    }

    private AdminView view(List<String> warnings) {
        List<TierView> tiers = new ArrayList<>();
        for (QualityTier tier : registry.all()) {
            tiers.add(new TierView(tier.getCapability(), tier.getLevel(), tier.getCreditCost(), tier.getModelKeys(),
                    tier.getActiveModelKey(), tier.getFallbackModelKeys(),
                    tier.getModelKeys().stream().map(key -> models.find(key).map(this::summary).orElse(null))
                            .filter(java.util.Objects::nonNull).toList(),
                    tier.getUpdatedAt()));
        }
        Map<AiCapability, List<ModelSummary>> candidates = new EnumMap<>(AiCapability.class);
        for (AiCapability capability : AiCapability.values()) {
            candidates.put(capability, models.byCapability(capability).stream().map(this::summary).toList());
        }
        QualitySettings settings = registry.settings();
        Map<AiCapability, QualityLevel> defaults = new EnumMap<>(AiCapability.class);
        for (AiCapability capability : AiCapability.values()) {
            defaults.put(capability, registry.defaultLevel(capability));
        }
        return new AdminView(tiers, candidates, defaults, settings.getSpeechStepsPerCharge(), warnings);
    }

    private ModelSummary summary(ModelDefinition model) {
        return new ModelSummary(model.getKey(), model.displayNameOrKey(), model.getProviderModelId(), model.getTier(),
                model.isEnabled(), model.getCreditCost(),
                registry.levelOf(model.getCapability(), model.getKey()).orElse(null));
    }

    private static List<String> clean(List<String> keys) {
        if (keys == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(keys.stream().map(QualityTierService::blankToNull)
                .filter(java.util.Objects::nonNull).toList());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Map<String, String> describe(QualityTier tier) {
        Map<String, String> values = new LinkedHashMap<>();
        if (tier == null) {
            return values;
        }
        values.put("tier", tier.getId());
        values.put("creditCost", String.valueOf(tier.getCreditCost()));
        values.put("models", String.join(",", tier.getModelKeys()));
        values.put("active", String.valueOf(tier.getActiveModelKey()));
        values.put("fallbacks", String.join(",", tier.getFallbackModelKeys()));
        return values;
    }

    private static Map<String, String> describe(QualitySettings settings) {
        Map<String, String> values = new LinkedHashMap<>();
        settings.getDefaultLevels().forEach((capability, level) -> values.put("default." + capability, String.valueOf(level)));
        values.put("speechStepsPerCharge", String.valueOf(settings.getSpeechStepsPerCharge()));
        return values;
    }

    /** Body of {@code PUT /quality-tiers/{capability}/{level}}. */
    public record TierRequest(Integer creditCost, List<String> modelKeys, String activeModelKey,
                              List<String> fallbackModelKeys) {
    }

    /** Body of {@code PUT /quality-tiers/settings}; a null field is left as it is. */
    public record SettingsRequest(Map<AiCapability, QualityLevel> defaultLevels, Integer speechStepsPerCharge) {
    }

    /** @param level the level this model is in for its capability, or null */
    public record ModelSummary(String key, String displayName, String providerModelId, ModelTier tier,
                               boolean enabled, int modelCreditCost, QualityLevel level) {
    }

    public record TierView(AiCapability capability, QualityLevel level, int creditCost, List<String> modelKeys,
                           String activeModelKey, List<String> fallbackModelKeys, List<ModelSummary> models,
                           LocalDateTime updatedAt) {
    }

    /**
     * @param candidates every model per capability, with the level each is in (null = in none), for the add list
     * @param warnings   non-blocking notes from the last save (e.g. a higher level priced below a lower one)
     */
    public record AdminView(List<TierView> tiers, Map<AiCapability, List<ModelSummary>> candidates,
                            Map<AiCapability, QualityLevel> defaultLevels, int speechStepsPerCharge,
                            List<String> warnings) {
    }
}
