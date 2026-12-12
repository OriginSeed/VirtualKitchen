package com.processVisualisation.virtualKitchen.analytics.event;

import com.processVisualisation.virtualKitchen.analytics.consent.ConsentService;
import com.processVisualisation.virtualKitchen.analytics.posthog.PostHogForwarder;
import com.processVisualisation.virtualKitchen.auth.model.User;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Records product usage events in {@code user_events}.
 * <p>
 * Rules:
 * <ul>
 *   <li><b>Consent first.</b> Nothing is written unless {@link ConsentService#analyticsAllowed} says yes.</li>
 *   <li><b>Never in the way.</b> {@link #track} returns at once; the consent check and the write happen on one
 *       background thread with a bounded queue. A full queue or a failed write drops the event and is counted, never
 *       thrown: analytics must not break or slow a user's request.</li>
 *   <li><b>No personal data.</b> Callers pass ids, counts and choices only; client info is reduced to coarse
 *       categories by {@link ClientInfo}.</li>
 * </ul>
 * Also keeps {@code users.lastActiveAt} fresh (at most one write per user per hour) for churn segments, and copies
 * each stored event to PostHog when that is configured ({@link PostHogForwarder}).
 */
@Service
public class ProductEventService {

    private static final Logger log = LoggerFactory.getLogger(ProductEventService.class);

    static final int QUEUE_CAPACITY = 10_000;
    static final long ACTIVE_WRITE_INTERVAL_MS = 60 * 60 * 1000L;
    static final int EXPORT_LIMIT = 10_000;

    private final MongoTemplate mongo;
    private final ConsentService consent;
    private final PostHogForwarder posthog;
    private final ExecutorService executor;
    private final Clock clock;
    private final boolean enabled;

    private final Map<Long, Long> lastActiveWrite = new ConcurrentHashMap<>();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong written = new AtomicLong();

    @Autowired
    public ProductEventService(MongoTemplate mongo, ConsentService consent, PostHogForwarder posthog,
                               @Value("${vk.analytics.enabled:true}") boolean enabled) {
        this(mongo, consent, posthog, defaultExecutor(), Clock.systemUTC(), enabled);
    }

    ProductEventService(MongoTemplate mongo, ConsentService consent, PostHogForwarder posthog,
                        ExecutorService executor, Clock clock, boolean enabled) {
        this.mongo = mongo;
        this.consent = consent;
        this.posthog = posthog;
        this.executor = executor;
        this.clock = clock;
        this.enabled = enabled;
    }

    private static ExecutorService defaultExecutor() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(QUEUE_CAPACITY),
                r -> {
                    Thread t = new Thread(r, "product-events");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    /** A server-side event for the given user. */
    public void track(Long userId, String name, Map<String, Object> props, ClientInfo client) {
        track(userId, name, props, client, "server", null, null);
    }

    /**
     * Queues one event. Returns immediately; the event is dropped if the user has not allowed analytics.
     *
     * @param ts when it happened (web events carry the browser's time); null means now
     */
    public void track(Long userId, String name, Map<String, Object> props, ClientInfo client,
                      String source, String sessionId, Instant ts) {
        if (!enabled || userId == null || name == null) {
            return;
        }
        ClientInfo info = client != null ? client : ClientInfo.UNKNOWN;
        Instant when = ts != null ? ts : clock.instant();
        try {
            executor.execute(() -> write(userId, name, props, info, source, sessionId, when));
        } catch (RejectedExecutionException e) {
            long n = dropped.incrementAndGet();
            if (n == 1 || n % 1000 == 0) {
                log.warn("event=product_event_dropped reason=queue_full droppedTotal={}", n);
            }
        }
    }

    private void write(Long userId, String name, Map<String, Object> props, ClientInfo info,
                       String source, String sessionId, Instant ts) {
        try {
            if (!consent.analyticsAllowed(userId)) {
                return;
            }
            ProductEvent event = new ProductEvent();
            event.setUserId(userId);
            event.setName(name);
            event.setProps(props == null || props.isEmpty() ? null : props);
            event.setSource(source);
            event.setSessionId(sessionId);
            event.setDevice(info.device());
            event.setOs(info.os());
            event.setBrowser(info.browser());
            event.setLanguage(info.language());
            event.setCountry(info.country());
            event.setTs(ts);
            mongo.insert(event);
            written.incrementAndGet();
            posthog.forward(event);
            touchLastActive(userId);
        } catch (RuntimeException e) {
            long n = dropped.incrementAndGet();
            log.warn("event=product_event_write_failed name={} reason=\"{}\" droppedTotal={}", name, e.getMessage(), n);
        }
    }

    private void touchLastActive(Long userId) {
        long now = clock.millis();
        Long last = lastActiveWrite.get(userId);
        if (last != null && now - last < ACTIVE_WRITE_INTERVAL_MS) {
            return;
        }
        lastActiveWrite.put(userId, now);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(userId)),
                Update.update("lastActiveAt", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)), User.class);
    }

    /** The user's own events, newest first (data access request). */
    public List<ProductEvent> exportForUser(Long userId) {
        Query query = Query.query(Criteria.where("userId").is(userId))
                .with(Sort.by(Sort.Direction.DESC, "ts"))
                .limit(EXPORT_LIMIT);
        return mongo.find(query, ProductEvent.class);
    }

    /**
     * Erases the user's events (erasure request or account deletion), here and in PostHog. Returns how many were
     * removed here.
     */
    public long deleteForUser(Long userId) {
        lastActiveWrite.remove(userId);
        long removed = mongo.remove(Query.query(Criteria.where("userId").is(userId)), ProductEvent.class)
                .getDeletedCount();
        log.info("event=product_events_erased userId={} removed={}", userId, removed);
        posthog.deletePerson(userId);
        return removed;
    }

    long droppedCount() {
        return dropped.get();
    }

    long writtenCount() {
        return written.get();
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
