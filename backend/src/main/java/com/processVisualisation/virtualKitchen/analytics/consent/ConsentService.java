package com.processVisualisation.virtualKitchen.analytics.consent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stores and answers the user's analytics consent. Tracking is opt-in everywhere: no record, or a record for an
 * older privacy policy version, means "no analytics".
 * <p>
 * {@link #analyticsAllowed} is called for every tracked action, so answers are cached in memory and the cache entry is
 * replaced whenever the user changes their choice on this instance. With several backend instances a change reaches
 * the others within {@link #CACHE_TTL_MS}.
 */
@Service
public class ConsentService {

    private static final Logger log = LoggerFactory.getLogger(ConsentService.class);

    static final long CACHE_TTL_MS = 60_000;
    private static final int CACHE_MAX = 50_000;
    static final Set<String> SOURCES = Set.of("banner", "settings", "gpc");

    private final MongoTemplate mongo;
    private final String policyVersion;
    private final Clock clock;
    private final Map<Long, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(boolean analytics, long at) {
    }

    @Autowired
    public ConsentService(MongoTemplate mongo,
                          @Value("${vk.privacy.policy-version:2026-11-29}") String policyVersion) {
        this(mongo, policyVersion, Clock.systemUTC());
    }

    ConsentService(MongoTemplate mongo, String policyVersion, Clock clock) {
        this.mongo = mongo;
        this.policyVersion = policyVersion;
        this.clock = clock;
    }

    /** The privacy policy version currently in force; the client asks again when the stored choice is older. */
    public String currentPolicyVersion() {
        return policyVersion;
    }

    public Optional<UserConsent> find(Long userId) {
        return Optional.ofNullable(mongo.findById(userId, UserConsent.class));
    }

    /** Saves the user's choice, appends it to the consent log, and refreshes the cache. */
    public UserConsent save(Long userId, boolean analytics, boolean replay, String source) {
        String safeSource = source != null && SOURCES.contains(source) ? source : "settings";
        Instant now = clock.instant();

        UserConsent consent = new UserConsent();
        consent.setUserId(userId);
        consent.setAnalytics(analytics);
        // Replay without analytics makes no sense: replay rides on the analytics SDK.
        consent.setReplay(analytics && replay);
        consent.setPolicyVersion(policyVersion);
        consent.setSource(safeSource);
        consent.setUpdatedAt(now);
        mongo.save(consent);

        ConsentLogEntry entry = new ConsentLogEntry();
        entry.setUserId(userId);
        entry.setAnalytics(consent.isAnalytics());
        entry.setReplay(consent.isReplay());
        entry.setPolicyVersion(policyVersion);
        entry.setSource(safeSource);
        entry.setAt(now);
        mongo.save(entry);

        cache.put(userId, new Cached(consent.isAnalytics(), clock.millis()));
        log.info("event=consent_updated userId={} analytics={} replay={} source={} policyVersion={}",
                userId, consent.isAnalytics(), consent.isReplay(), safeSource, policyVersion);
        return consent;
    }

    /** Whether product analytics may be recorded for this user: an explicit yes for the current policy version. */
    public boolean analyticsAllowed(Long userId) {
        if (userId == null) {
            return false;
        }
        long now = clock.millis();
        Cached cached = cache.get(userId);
        if (cached != null && now - cached.at() < CACHE_TTL_MS) {
            return cached.analytics();
        }
        boolean allowed;
        try {
            allowed = find(userId)
                    .map(c -> c.isAnalytics() && policyVersion.equals(c.getPolicyVersion()))
                    .orElse(false);
        } catch (RuntimeException e) {
            // When in doubt, do not track.
            log.warn("event=consent_lookup_failed userId={} reason=\"{}\"", userId, e.getMessage());
            return false;
        }
        if (cache.size() >= CACHE_MAX) {
            cache.clear();
        }
        cache.put(userId, new Cached(allowed, now));
        return allowed;
    }

    /** Removes the user's current choice (account deletion). The consent log is kept as legal proof. */
    public void deleteCurrent(Long userId) {
        mongo.remove(Query.query(Criteria.where("_id").is(userId)), UserConsent.class);
        cache.remove(userId);
    }
}
