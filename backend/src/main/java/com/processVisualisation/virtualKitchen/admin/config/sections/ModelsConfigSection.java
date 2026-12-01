package com.processVisualisation.virtualKitchen.admin.config.sections;

import com.processVisualisation.virtualKitchen.admin.config.ConfigField;
import com.processVisualisation.virtualKitchen.admin.config.ConfigSection;
import com.processVisualisation.virtualKitchen.admin.config.models.AdminModel;
import com.processVisualisation.virtualKitchen.admin.config.models.AdminModelRepository;
import com.processVisualisation.virtualKitchen.ai.platform.credit.AiCreditProperties;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * Models &amp; credits: per model enabled / user-selectable / credit cost / fallback, the default model per
 * capability, and the one-time welcome credits. Applied to {@link AiModelRegistry} and {@link AiCreditProperties}.
 * <p>
 * Covers the configured models and the ones added from the admin panel ({@link AdminModel}); an added model's stored
 * values are its baseline here, so "reset" brings it back to how it was added.
 */
@Component
@Order(10)
public class ModelsConfigSection implements ConfigSection {

    private static final Logger log = LoggerFactory.getLogger(ModelsConfigSection.class);

    static final String DEFAULT_PREFIX = "default.";
    static final String MODEL_PREFIX = "model.";
    static final String SIGNUP_GRANT = "credits.signupGrant";
    /**
     * The monthly allocation this setting replaced. A value stored under it before credits became a one-time grant
     * is still accepted (as the welcome grant) so stored overrides keep applying; the admin page shows the new key.
     */
    static final String LEGACY_ALLOCATION = "credits.monthlyAllocation";

    private static final List<String> CREDIT_COSTS = IntStream.rangeClosed(0, 10).mapToObj(String::valueOf).toList();
    private static final List<String> GRANTS = List.of("0", "10", "25", "50", "100", "200", "500");

    private final AiModelRegistry registry;
    private final AiCreditProperties creditProperties;
    private final AdminModelRepository adminModels;
    private final int baselineGrant;

    public ModelsConfigSection(AiModelRegistry registry, AiCreditProperties creditProperties,
                               AdminModelRepository adminModels) {
        this.registry = registry;
        this.creditProperties = creditProperties;
        this.adminModels = adminModels;
        this.baselineGrant = creditProperties.getSignupGrant();
    }

    /** Configured models, then admin-added ones (in the order they were added). */
    private List<ModelDefinition> allModels(List<ModelDefinition> added) {
        List<ModelDefinition> all = new ArrayList<>(registry.baselineModels());
        all.addAll(added);
        return all;
    }

    private List<ModelDefinition> addedModels() {
        return adminModels.findAll().stream()
                .sorted(Comparator.comparing(AdminModel::getCreatedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(AdminModel::toDefinition)
                .toList();
    }

    /** Admin-added models live outside the overrides, so they must be applied at startup even without any. */
    @Override
    public boolean applyAtStartup() {
        return adminModels.count() > 0;
    }

    @Override
    public String id() {
        return "models";
    }

    @Override
    public String label() {
        return "Models & Credits";
    }

    @Override
    public String description() {
        return "Which models run by default, which users may choose, what each request costs in credits, and what a "
                + "model falls back to when the user is out of credits.";
    }

    @Override
    public List<ConfigField> fields(Map<String, String> overrides) {
        List<ModelDefinition> baseline = allModels(addedModels());
        Map<String, String> baselineDefaults = registry.baselineDefaults();
        List<ConfigField> fields = new ArrayList<>();

        for (AiCapability capability : AiCapability.values()) {
            List<String> keys = baseline.stream().filter(m -> m.getCapability() == capability)
                    .map(ModelDefinition::getKey).toList();
            if (keys.isEmpty()) {
                continue;
            }
            String key = DEFAULT_PREFIX + capability.name();
            String base = baselineDefaults.getOrDefault(capability.name(), "");
            fields.add(ConfigField.select(key, "Default " + capabilityLabel(capability) + " model", "Defaults",
                    keys, base, overrides.getOrDefault(key, base), overrides.containsKey(key),
                    "Used when the user has no preference of their own."));
        }
        String grant = String.valueOf(baselineGrant);
        fields.add(ConfigField.select(SIGNUP_GRANT, "Welcome credits", "Defaults", GRANTS,
                grant, overrides.getOrDefault(SIGNUP_GRANT, grant), overrides.containsKey(SIGNUP_GRANT),
                "Credits a new account gets once. They never reset; users buy more as credit packs."));

        for (ModelDefinition model : baseline) {
            String group = model.displayNameOrKey() + " · " + capabilityLabel(model.getCapability())
                    + " · " + model.getTier() + (model.isAdminAdded() ? " · added" : "");
            String prefix = MODEL_PREFIX + model.getKey() + ".";
            fields.add(Fields.toggle(prefix + "enabled", "Enabled", group, model.isEnabled(), overrides,
                    "A disabled model is never selected."));
            fields.add(Fields.toggle(prefix + "userSelectable", "Users can choose it", group, model.isUserSelectable(),
                    overrides, "Offered in the users' model picker."));
            fields.add(Fields.select(prefix + "creditCost", "Credits per request", group, CREDIT_COSTS,
                    String.valueOf(model.getCreditCost()), overrides, "Deducted for each successful request."));
            List<String> fallbacks = new ArrayList<>();
            fallbacks.add("");
            baseline.stream()
                    .filter(m -> m.getCapability() == model.getCapability() && !m.getKey().equals(model.getKey()))
                    .forEach(m -> fallbacks.add(m.getKey()));
            fields.add(Fields.select(prefix + "fallback", "Fallback when out of credits", group, fallbacks,
                    model.getFallbackModelKey() == null ? "" : model.getFallbackModelKey(), overrides,
                    "Empty means the request fails when the user can't pay."));
        }
        return fields;
    }

    /**
     * Stored settings that name a model which no longer exists (removed from config/ai-models.yml) are skipped and
     * logged, so retiring a configured model never blocks the rest of the section.
     */
    @Override
    public void apply(Map<String, String> overrides) {
        Map<String, Consumer<ModelDefinition>> edits = new LinkedHashMap<>();
        Map<String, String> defaults = new LinkedHashMap<>();
        Integer grant = null;
        Integer legacyGrant = null;

        Set<String> known = new HashSet<>();
        registry.baselineModels().forEach(model -> known.add(model.getKey()));
        List<ModelDefinition> added = addedModels();
        added.forEach(model -> known.add(model.getKey()));
        for (ModelDefinition model : added) {
            if (model.getFallbackModelKey() != null && !known.contains(model.getFallbackModelKey())) {
                log.warn("event=ai_model_fallback_dropped modelKey={} fallbackModelKey={} reason=unknown_model",
                        model.getKey(), model.getFallbackModelKey());
                model.setFallbackModelKey(null);
            }
        }

        for (Map.Entry<String, String> entry : overrides.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key.equals(SIGNUP_GRANT)) {
                grant = Integer.parseInt(value);
            } else if (key.equals(LEGACY_ALLOCATION)) {
                legacyGrant = Integer.parseInt(value);
            } else if (key.startsWith(DEFAULT_PREFIX)) {
                if (known.contains(value)) {
                    defaults.put(key.substring(DEFAULT_PREFIX.length()), value);
                } else {
                    log.warn("event=ai_model_override_skipped setting={} value={} reason=unknown_model", key, value);
                }
            } else if (key.startsWith(MODEL_PREFIX)) {
                int dot = key.lastIndexOf('.');
                String modelKey = key.substring(MODEL_PREFIX.length(), dot);
                String property = key.substring(dot + 1);
                boolean unknownFallback = "fallback".equals(property) && !value.isBlank() && !known.contains(value);
                if (!known.contains(modelKey) || unknownFallback) {
                    log.warn("event=ai_model_override_skipped setting={} value={} reason=unknown_model", key, value);
                    continue;
                }
                Consumer<ModelDefinition> edit = modelEdit(property, value);
                edits.merge(modelKey, edit, Consumer::andThen);
            } else {
                throw new IllegalArgumentException("Unknown models setting '" + key + "'");
            }
        }

        registry.apply(added, edits, defaults);
        creditProperties.setSignupGrant(grant != null ? grant : legacyGrant != null ? legacyGrant : baselineGrant);
    }

    private static Consumer<ModelDefinition> modelEdit(String property, String value) {
        return switch (property) {
            case "enabled" -> m -> m.setEnabled(Boolean.parseBoolean(value));
            case "userSelectable" -> m -> m.setUserSelectable(Boolean.parseBoolean(value));
            case "creditCost" -> {
                int cost = Integer.parseInt(value);
                yield m -> m.setCreditCost(cost);
            }
            case "fallback" -> m -> m.setFallbackModelKey(value.isBlank() ? null : value);
            default -> throw new IllegalArgumentException("Unknown model setting '" + property + "'");
        };
    }

    static String capabilityLabel(AiCapability capability) {
        return switch (capability) {
            case TEXT_TO_TEXT -> "text";
            case TEXT_TO_IMAGE -> "image";
            case TEXT_TO_SPEECH -> "speech";
        };
    }
}
