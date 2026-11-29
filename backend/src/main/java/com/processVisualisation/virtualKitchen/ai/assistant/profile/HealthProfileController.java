package com.processVisualisation.virtualKitchen.ai.assistant.profile;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/** The current user's diet and health profile (Account Settings → Diet &amp; health). */
@RestController
@RequestMapping("/api/v1/users/me/health-profile")
public class HealthProfileController {

    private final HealthProfileService service;

    public HealthProfileController(HealthProfileService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<ProfileView> get() {
        return ok("Health profile", ProfileView.of(service.get(CurrentUser.requireUserId())));
    }

    @PutMapping
    public ApiResponse<ProfileView> update(@RequestBody HealthProfileService.UpdateRequest request) {
        UserHealthProfile saved = service.save(CurrentUser.requireUserId(), request);
        return ok("Health profile saved", ProfileView.of(saved));
    }

    public record ProfileView(String dietPattern, List<String> allergies, List<String> conditions, List<String> goals,
                              Integer dailyCalorieTarget, String notes, boolean useInAi, LocalDateTime updatedAt,
                              List<String> dietPatterns) {
        static ProfileView of(UserHealthProfile p) {
            return new ProfileView(p.getDietPattern(), p.getAllergies(), p.getConditions(), p.getGoals(),
                    p.getDailyCalorieTarget(), p.getNotes(), p.isUseInAi(), p.getUpdatedAt(),
                    HealthProfileService.DIET_PATTERNS.stream().sorted().toList());
        }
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
