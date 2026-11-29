package com.processVisualisation.virtualKitchen.analytics.event;

import com.processVisualisation.virtualKitchen.analytics.consent.ConsentService;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Browser-side product events, and the user's own analytics data (export and erase).
 * <p>
 * Web events are untrusted input: only names in {@link EventNames#WEB_EVENTS} are kept, props are cut down to a few
 * short scalar values, and the user is always the caller from the token.
 */
@RestController
public class ProductEventController {

    static final int MAX_BATCH = 50;
    static final int MAX_PROPS = 10;
    static final int MAX_STRING = 120;
    private static final Pattern PROP_KEY = Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]{0,31}$");
    private static final Pattern SESSION_ID = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    private static final Duration MAX_CLOCK_SKEW = Duration.ofHours(24);

    private final ProductEventService events;
    private final ConsentService consent;

    public ProductEventController(ProductEventService events, ConsentService consent) {
        this.events = events;
        this.consent = consent;
    }

    @PostMapping("/api/v1/events")
    public ApiResponse<Map<String, Integer>> ingest(@Valid @RequestBody Batch batch, HttpServletRequest request) {
        Long userId = CurrentUser.requireUserId();
        ClientInfo client = ClientInfo.from(request);
        Instant now = Instant.now();
        int accepted = 0;
        for (WebEvent e : batch.events()) {
            if (e == null || e.name() == null || !EventNames.WEB_EVENTS.contains(e.name())) {
                continue;
            }
            String sessionId = e.sessionId() != null && SESSION_ID.matcher(e.sessionId()).matches() ? e.sessionId() : null;
            events.track(userId, e.name(), sanitize(e.props()), client, "web", sessionId, clampTs(e.ts(), now));
            accepted++;
        }
        return ok("Events received", Map.of("accepted", accepted));
    }

    /** Everything we hold about the caller's product usage (GDPR access / portability). */
    @GetMapping("/api/v1/users/me/analytics")
    public ApiResponse<Map<String, Object>> export() {
        Long userId = CurrentUser.requireUserId();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("consent", consent.find(userId).orElse(null));
        data.put("events", events.exportForUser(userId));
        return ok("Your analytics data", data);
    }

    /** Erases the caller's product events. Their consent choice stays, so tracking does not silently restart. */
    @DeleteMapping("/api/v1/users/me/analytics")
    public ApiResponse<Map<String, Long>> erase() {
        long removed = events.deleteForUser(CurrentUser.requireUserId());
        return ok("Your analytics data was deleted", Map.of("removed", removed));
    }

    static Map<String, Object> sanitize(Map<String, Object> props) {
        if (props == null || props.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> clean = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : props.entrySet()) {
            if (clean.size() >= MAX_PROPS) {
                break;
            }
            String key = entry.getKey();
            Object value = entry.getValue();
            if (key == null || !PROP_KEY.matcher(key).matches()) {
                continue;
            }
            if (value instanceof String s) {
                clean.put(key, s.length() > MAX_STRING ? s.substring(0, MAX_STRING) : s);
            } else if (value instanceof Number || value instanceof Boolean) {
                clean.put(key, value);
            }
        }
        return clean;
    }

    static Instant clampTs(Instant ts, Instant now) {
        if (ts == null || Duration.between(ts, now).abs().compareTo(MAX_CLOCK_SKEW) > 0) {
            return now;
        }
        return ts;
    }

    public record Batch(@NotNull @Size(min = 1, max = MAX_BATCH) List<WebEvent> events) {
    }

    public record WebEvent(String name, Map<String, Object> props, String sessionId, Instant ts) {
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
