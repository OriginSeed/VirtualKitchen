package com.processVisualisation.virtualKitchen.ai.assistant.profile;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads and saves a user's {@link UserHealthProfile}, cleaning what the client sends, and writes the short summary
 * the recipe assistant puts in its prompt.
 */
@Service
public class HealthProfileService {

    public static final Set<String> DIET_PATTERNS = Set.of(
            "vegetarian", "vegan", "pescatarian", "eggetarian", "keto", "low-carb", "paleo", "mediterranean",
            "halal", "kosher", "jain");

    static final int MAX_ITEMS = 15;
    static final int MAX_ITEM_LENGTH = 60;
    static final int MAX_NOTES_LENGTH = 500;
    static final int MIN_CALORIES = 800;
    static final int MAX_CALORIES = 6000;

    private final UserHealthProfileRepository repository;

    public HealthProfileService(UserHealthProfileRepository repository) {
        this.repository = repository;
    }

    /** The saved profile, or an empty one (nothing saved yet). */
    public UserHealthProfile get(Long userId) {
        return repository.findById(userId).orElseGet(() -> {
            UserHealthProfile empty = new UserHealthProfile();
            empty.setUserId(userId);
            return empty;
        });
    }

    /** The profile to give the AI, or empty when none is saved, it is switched off, or it says nothing. */
    public Optional<UserHealthProfile> forAi(Long userId) {
        return repository.findById(userId).filter(UserHealthProfile::isUseInAi).filter(p -> !isBlank(p));
    }

    public UserHealthProfile save(Long userId, UpdateRequest request) {
        UserHealthProfile profile = get(userId);
        profile.setDietPattern(dietPattern(request.dietPattern()));
        profile.setAllergies(cleanList(request.allergies(), "allergies"));
        profile.setConditions(cleanList(request.conditions(), "conditions"));
        profile.setGoals(cleanList(request.goals(), "goals"));
        profile.setDailyCalorieTarget(calories(request.dailyCalorieTarget()));
        profile.setNotes(notes(request.notes()));
        profile.setUseInAi(request.useInAi() == null || request.useInAi());
        profile.setUpdatedAt(LocalDateTime.now());
        return repository.save(profile);
    }

    /**
     * The profile as short labelled lines for a prompt, or null when there is nothing to say. Only labels the user
     * chose are included; no ids or account details.
     */
    public static String promptSummary(UserHealthProfile profile) {
        if (profile == null || isBlank(profile)) {
            return null;
        }
        Map<String, String> lines = new LinkedHashMap<>();
        if (profile.getDietPattern() != null) {
            lines.put("Diet", profile.getDietPattern());
        }
        if (!profile.getAllergies().isEmpty()) {
            lines.put("Allergies / must avoid", String.join(", ", profile.getAllergies()));
        }
        if (!profile.getConditions().isEmpty()) {
            lines.put("Health conditions", String.join(", ", profile.getConditions()));
        }
        if (!profile.getGoals().isEmpty()) {
            lines.put("Goals", String.join(", ", profile.getGoals()));
        }
        if (profile.getDailyCalorieTarget() != null) {
            lines.put("Daily calorie target", profile.getDailyCalorieTarget() + " kcal");
        }
        if (StringUtils.hasText(profile.getNotes())) {
            lines.put("Notes", profile.getNotes());
        }
        StringBuilder out = new StringBuilder();
        lines.forEach((label, value) -> out.append("- ").append(label).append(": ").append(value).append('\n'));
        return out.toString().trim();
    }

    static boolean isBlank(UserHealthProfile p) {
        return p.getDietPattern() == null
                && empty(p.getAllergies()) && empty(p.getConditions()) && empty(p.getGoals())
                && p.getDailyCalorieTarget() == null && !StringUtils.hasText(p.getNotes());
    }

    private static boolean empty(List<String> list) {
        return list == null || list.isEmpty();
    }

    private static String dietPattern(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!DIET_PATTERNS.contains(normalized)) {
            throw new IllegalArgumentException("Unknown diet: " + value.trim());
        }
        return normalized;
    }

    static List<String> cleanList(List<String> values, String field) {
        List<String> out = new ArrayList<>();
        if (values == null) {
            return out;
        }
        for (String value : values) {
            if (!StringUtils.hasText(value)) {
                continue;
            }
            String item = value.trim().replaceAll("\\s+", " ");
            if (item.length() > MAX_ITEM_LENGTH) {
                throw new IllegalArgumentException("Each " + field + " entry can be at most " + MAX_ITEM_LENGTH + " characters");
            }
            boolean duplicate = out.stream().anyMatch(existing -> existing.equalsIgnoreCase(item));
            if (!duplicate) {
                out.add(item);
            }
        }
        if (out.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("You can list at most " + MAX_ITEMS + " " + field);
        }
        return out;
    }

    private static Integer calories(Integer value) {
        if (value == null) {
            return null;
        }
        if (value < MIN_CALORIES || value > MAX_CALORIES) {
            throw new IllegalArgumentException("Daily calories must be between " + MIN_CALORIES + " and " + MAX_CALORIES);
        }
        return value;
    }

    private static String notes(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_NOTES_LENGTH) {
            throw new IllegalArgumentException("Notes can be at most " + MAX_NOTES_LENGTH + " characters");
        }
        return trimmed;
    }

    /** The whole profile as the client edits it; null lists mean empty, null {@code useInAi} means on. */
    public record UpdateRequest(String dietPattern, List<String> allergies, List<String> conditions, List<String> goals,
                                Integer dailyCalorieTarget, String notes, Boolean useInAi) {
    }
}
