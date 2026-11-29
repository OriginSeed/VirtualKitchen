package com.processVisualisation.virtualKitchen.analytics.consent;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDateTime;

/** The signed-in user's privacy choice (cookie banner and Settings → Privacy). */
@RestController
@RequestMapping("/api/v1/users/me/consent")
public class ConsentController {

    private final ConsentService consentService;

    public ConsentController(ConsentService consentService) {
        this.consentService = consentService;
    }

    @GetMapping
    public ApiResponse<ConsentView> get() {
        Long userId = CurrentUser.requireUserId();
        ConsentView view = consentService.find(userId)
                .map(c -> ConsentView.of(c, consentService.currentPolicyVersion()))
                .orElseGet(() -> ConsentView.none(consentService.currentPolicyVersion()));
        return ok("Consent", view);
    }

    @PutMapping
    public ApiResponse<ConsentView> update(@Validated @RequestBody UpdateRequest request) {
        UserConsent saved = consentService.save(CurrentUser.requireUserId(), request.analytics(),
                Boolean.TRUE.equals(request.replay()), request.source());
        return ok("Consent saved", ConsentView.of(saved, consentService.currentPolicyVersion()));
    }

    public record UpdateRequest(@NotNull Boolean analytics, Boolean replay, @Size(max = 16) String source) {
    }

    /**
     * @param decided whether the user has chosen for the current policy version; false means show the banner
     */
    public record ConsentView(boolean decided, boolean analytics, boolean replay, String policyVersion,
                              String currentPolicyVersion, String source, Instant updatedAt) {
        static ConsentView of(UserConsent c, String current) {
            boolean decided = current.equals(c.getPolicyVersion());
            return new ConsentView(decided, decided && c.isAnalytics(), decided && c.isReplay(),
                    c.getPolicyVersion(), current, c.getSource(), c.getUpdatedAt());
        }

        static ConsentView none(String current) {
            return new ConsentView(false, false, false, null, current, null, null);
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
