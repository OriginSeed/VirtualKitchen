package com.processVisualisation.virtualKitchen.ai.platform.preference;

import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The current user's own AI choices (Account Settings): a quality level (LOW / MEDIUM / HIGH) for text, images and
 * narration. Credits are charged at the level's price. Admins may also pin a specific model per capability.
 */
@RestController
@RequestMapping("/api/v1/users/me/ai-preferences")
public class AiPreferenceController {

    static final List<AiCapability> CHOOSABLE =
            List.of(AiCapability.TEXT_TO_TEXT, AiCapability.TEXT_TO_IMAGE, AiCapability.TEXT_TO_SPEECH);

    private final PreferredModelResolver resolver;

    public AiPreferenceController(PreferredModelResolver resolver) {
        this.resolver = resolver;
    }

    @GetMapping
    public ApiResponse<PreferencesView> get() {
        return ok("AI preferences", view(CurrentUser.requireUserId()));
    }

    /**
     * Body: {@code {"qualityLevels": {"TEXT_TO_TEXT": "HIGH" | null, ...}}}; admins may add
     * {@code "modelKeys": {"TEXT_TO_IMAGE": "<model key>" | null}} to pin a model (null clears the pin).
     */
    @PutMapping
    public ApiResponse<PreferencesView> update(@RequestBody UpdateRequest request) {
        Long userId = CurrentUser.requireUserId();
        if (request.qualityLevels() != null) {
            Map<AiCapability, QualityLevel> levels = new EnumMap<>(AiCapability.class);
            request.qualityLevels().forEach((capability, level) -> levels.put(choosable(capability), level));
            resolver.saveLevels(userId, levels);
        }
        if (request.modelKeys() != null && !request.modelKeys().isEmpty()) {
            Map<AiCapability, String> choices = new EnumMap<>(AiCapability.class);
            request.modelKeys().forEach((capability, key) -> choices.put(choosable(capability), key));
            if (resolver.tiers() == null) {
                resolver.save(userId, choices);
            } else {
                CurrentUser.requireAdmin();
                resolver.saveAdminModels(userId, choices);
            }
        }
        return ok("AI preferences saved", view(userId));
    }

    private static AiCapability choosable(String capability) {
        AiCapability parsed = AiCapability.valueOf(capability);
        if (!CHOOSABLE.contains(parsed)) {
            throw new IllegalArgumentException(capability + " can't be chosen");
        }
        return parsed;
    }

    private PreferencesView view(Long userId) {
        boolean admin = CurrentUser.isAdmin();
        PreferredModelResolver.Choices choices = resolver.choicesOf(userId);
        Map<String, String> saved = choices.saved();
        Map<String, String> selected = new LinkedHashMap<>();
        Map<String, String> effective = new LinkedHashMap<>();
        Map<String, QualityLevel> levels = new LinkedHashMap<>();
        Map<String, QualityLevel> effectiveLevels = new LinkedHashMap<>();
        for (AiCapability capability : CHOOSABLE) {
            String name = capability.name();
            ResolvedChoice choice;
            try {
                choice = choices.resolveChoice(capability);
            } catch (IllegalStateException e) {
                choice = null;
            }
            effectiveLevels.put(name, choice == null ? null : choice.level());
            if (resolver.tiers() == null) {
                // A stale saved choice reads as "no choice": that is what requests will do.
                selected.put(name, choices.preferred(capability).map(m -> m.getKey()).orElse(null));
                effective.put(name, choice == null ? null : choice.model().getKey());
            } else {
                levels.put(name, choices.savedLevel(capability).orElse(null));
                // Model names are the admins' business: users only see levels.
                selected.put(name, admin ? choices.savedAdminModel(capability).map(m -> m.getKey()).orElse(null) : null);
                effective.put(name, admin && choice != null ? choice.model().getKey() : null);
            }
        }
        boolean staleChoice = resolver.tiers() == null && CHOOSABLE.stream()
                .anyMatch(c -> saved.get(c.name()) != null && selected.get(c.name()) == null);
        return new PreferencesView(selected, effective, staleChoice, levels, effectiveLevels,
                admin && resolver.tiers() != null);
    }

    /**
     * @param qualityLevels per capability, a level (null = keep / use the default when the key is present with null)
     * @param modelKeys     admins only: a specific model per capability (null or blank clears it)
     */
    public record UpdateRequest(Map<String, QualityLevel> qualityLevels, Map<String, String> modelKeys) {
    }

    /**
     * @param modelKeys       admins: their pinned model per capability (null = none); always null for other users
     * @param effective       admins: the model each capability's requests run on now; null for other users
     * @param staleChoice     a saved model choice is no longer offered (only without quality levels)
     * @param qualityLevels   the user's saved level per capability (null = the default level)
     * @param effectiveLevels the level each capability's requests are charged at now (null = a pinned model)
     * @param canPinModels    the caller is an admin, so the UI may offer specific models next to the levels
     */
    public record PreferencesView(Map<String, String> modelKeys, Map<String, String> effective, boolean staleChoice,
                                  Map<String, QualityLevel> qualityLevels, Map<String, QualityLevel> effectiveLevels,
                                  boolean canPinModels) {
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return ApiResponse.<T>builder()
                .success(true)
                .message(message)
                .data(data)
                .timestamp(LocalDateTime.now())
                .build();
    }
}
