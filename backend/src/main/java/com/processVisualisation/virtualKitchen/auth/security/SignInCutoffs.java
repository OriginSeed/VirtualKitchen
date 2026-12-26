package com.processVisualisation.virtualKitchen.auth.security;

import com.processVisualisation.virtualKitchen.auth.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ConcurrentHashMap;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Which accounts ended their earlier sign-ins (by resetting the password), and when. Access tokens can't be taken
 * back, so the ones issued before that moment are refused here. Kept in memory, because every request asks; read again
 * every minute for resets made on another server.
 */
@Component
public class SignInCutoffs {

    private static final Logger log = LoggerFactory.getLogger(SignInCutoffs.class);

    private final MongoTemplate mongoTemplate;
    private final Duration tokenLifetime;
    private final ConcurrentHashMap<Long, Instant> validFrom = new ConcurrentHashMap<>();

    public SignInCutoffs(MongoTemplate mongoTemplate, @Value("${app.jwt.expiration-ms}") long tokenLifetimeMs) {
        this.mongoTemplate = mongoTemplate;
        this.tokenLifetime = Duration.ofMillis(tokenLifetimeMs);
    }

    @Scheduled(fixedDelay = 60_000)
    public void refresh() {
        // Tokens from before an older reset have expired by themselves.
        Instant oldest = Instant.now().minus(tokenLifetime);
        try {
            Query recent = Query.query(where("signInsValidFrom").gt(oldest));
            recent.fields().include("signInsValidFrom");
            mongoTemplate.find(recent, User.class).forEach(user -> endBefore(user.getId(), user.getSignInsValidFrom()));
            validFrom.values().removeIf(from -> from.isBefore(oldest));
        } catch (RuntimeException e) {
            log.warn("event=sign_in_cutoffs_not_refreshed errorType={}", e.getClass().getSimpleName());
        }
    }

    /** Refuses this user's tokens issued before {@code from}. */
    public void endBefore(Long userId, Instant from) {
        validFrom.merge(userId, from, (known, other) -> known.isAfter(other) ? known : other);
    }

    /** @param issuedAt when the token was issued; tokens carry whole seconds only */
    public boolean isValid(Long userId, Instant issuedAt) {
        Instant from = validFrom.get(userId);
        return from == null || (issuedAt != null && !issuedAt.isBefore(from.truncatedTo(ChronoUnit.SECONDS)));
    }
}
