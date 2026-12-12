package com.processVisualisation.virtualKitchen.analytics.posthog;

import com.processVisualisation.virtualKitchen.analytics.event.ProductEvent;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Copies product events that were already allowed and stored (see {@code ProductEventService}) to PostHog, and
 * erases a user's PostHog person when their analytics data is erased.
 * <p>
 * Off unless {@code vk.posthog.host} and {@code vk.posthog.project-api-key} are set. Like the Mongo writer it never
 * gets in the way: one background thread, a bounded queue, failures dropped and counted. What is sent is exactly
 * what {@code user_events} holds (ids, counts, choices, coarse client info) with PostHog's IP geolocation turned
 * off, because the request comes from our server, not from the user.
 */
@Service
public class PostHogForwarder {

    private static final Logger log = LoggerFactory.getLogger(PostHogForwarder.class);

    static final int QUEUE_CAPACITY = 10_000;
    static final String LIB = "virtual-kitchen-server";

    private final RestClient http;
    private final String projectApiKey;
    private final String projectId;
    private final String personalApiKey;
    private final ExecutorService executor;
    private final boolean enabled;

    private final AtomicLong dropped = new AtomicLong();

    @Autowired
    public PostHogForwarder(@Value("${vk.posthog.host:}") String host,
                            @Value("${vk.posthog.project-api-key:}") String projectApiKey,
                            @Value("${vk.posthog.project-id:}") String projectId,
                            @Value("${vk.posthog.personal-api-key:}") String personalApiKey,
                            @Value("${vk.posthog.timeout-ms:5000}") long timeoutMs) {
        this(isBlank(host) ? null : restClient(host, timeoutMs), projectApiKey, projectId, personalApiKey,
                defaultExecutor());
    }

    PostHogForwarder(RestClient http, String projectApiKey, String projectId, String personalApiKey,
                     ExecutorService executor) {
        this.http = http;
        this.projectApiKey = projectApiKey;
        this.projectId = projectId;
        this.personalApiKey = personalApiKey;
        this.executor = executor;
        this.enabled = http != null && !isBlank(projectApiKey);
        if (enabled) {
            log.info("event=posthog_forwarding_enabled erasure={}", erasureConfigured() ? "api" : "manual");
        }
    }

    private static RestClient restClient(String host, long timeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        Duration timeout = Duration.ofMillis(Math.max(1L, timeoutMs));
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        return RestClient.builder()
                .baseUrl(host.endsWith("/") ? host.substring(0, host.length() - 1) : host)
                .requestFactory(factory)
                .build();
    }

    private static ExecutorService defaultExecutor() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(QUEUE_CAPACITY),
                r -> {
                    Thread t = new Thread(r, "posthog-forwarder");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    public boolean enabled() {
        return enabled;
    }

    /** Queues one stored event for PostHog. Returns at once. */
    public void forward(ProductEvent event) {
        if (!enabled || event == null || event.getUserId() == null) {
            return;
        }
        Map<String, Object> body = captureBody(event);
        submit(() -> {
            try {
                http.post().uri("/capture/")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .toBodilessEntity();
            } catch (RuntimeException e) {
                long n = dropped.incrementAndGet();
                if (n == 1 || n % 100 == 0) {
                    log.warn("event=posthog_capture_failed name={} reason=\"{}\" droppedTotal={}",
                            event.getName(), e.getMessage(), n);
                }
            }
        });
    }

    /**
     * Erases the user's PostHog person and their events. Runs after anything already queued for them, so nothing
     * queued before the erasure lands afterwards.
     */
    public void deletePerson(Long userId) {
        if (!enabled || userId == null) {
            return;
        }
        if (!erasureConfigured()) {
            log.warn("event=posthog_erasure_manual userId={} action=\"delete this person in PostHog by hand, or set "
                    + "VK_POSTHOG_PROJECT_ID and VK_POSTHOG_PERSONAL_API_KEY\"", userId);
            return;
        }
        submit(() -> {
            try {
                int removed = 0;
                for (String uuid : personIds(userId)) {
                    http.delete().uri("/api/projects/{project}/persons/{uuid}/?delete_events=true", projectId, uuid)
                            .header("Authorization", "Bearer " + personalApiKey)
                            .retrieve()
                            .toBodilessEntity();
                    removed++;
                }
                log.info("event=posthog_person_erased userId={} persons={}", userId, removed);
            } catch (RuntimeException e) {
                log.error("event=posthog_erasure_failed userId={} reason=\"{}\" action=\"delete this person in "
                        + "PostHog by hand\"", userId, e.getMessage());
            }
        });
    }

    @SuppressWarnings("unchecked")
    private List<String> personIds(Long userId) {
        Map<String, Object> page = http.get()
                .uri("/api/projects/{project}/persons/?distinct_id={id}", projectId, String.valueOf(userId))
                .header("Authorization", "Bearer " + personalApiKey)
                .retrieve()
                .body(Map.class);
        if (page == null || !(page.get("results") instanceof List<?> results)) {
            return List.of();
        }
        return results.stream()
                .filter(Map.class::isInstance)
                .map(r -> ((Map<String, Object>) r).get("id"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .toList();
    }

    Map<String, Object> captureBody(ProductEvent event) {
        Map<String, Object> props = new LinkedHashMap<>();
        if (event.getProps() != null) {
            props.putAll(event.getProps());
        }
        putIfPresent(props, "source", event.getSource());
        putIfPresent(props, "device", event.getDevice());
        putIfPresent(props, "os", event.getOs());
        putIfPresent(props, "browser", event.getBrowser());
        putIfPresent(props, "language", event.getLanguage());
        putIfPresent(props, "country", event.getCountry());
        // Ties browser events to the session replay recorded in the same tab (the browser sends PostHog's id).
        putIfPresent(props, "$session_id", event.getSessionId());
        // Our server makes the request: its IP would geolocate the data centre, and the user's must not be sent.
        props.put("$geoip_disable", true);
        props.put("$lib", LIB);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("api_key", projectApiKey);
        body.put("event", event.getName());
        body.put("distinct_id", String.valueOf(event.getUserId()));
        body.put("properties", props);
        if (event.getTs() != null) {
            body.put("timestamp", event.getTs().toString());
        }
        return body;
    }

    private void submit(Runnable task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            long n = dropped.incrementAndGet();
            if (n == 1 || n % 1000 == 0) {
                log.warn("event=posthog_forward_dropped reason=queue_full droppedTotal={}", n);
            }
        }
    }

    private boolean erasureConfigured() {
        return !isBlank(projectId) && !isBlank(personalApiKey);
    }

    private static void putIfPresent(Map<String, Object> props, String key, String value) {
        if (value != null && !value.isBlank()) {
            props.put(key, value);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    long droppedCount() {
        return dropped.get();
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }
}
