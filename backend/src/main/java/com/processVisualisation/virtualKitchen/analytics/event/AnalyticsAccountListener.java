package com.processVisualisation.virtualKitchen.analytics.event;

import com.processVisualisation.virtualKitchen.analytics.consent.ConsentService;
import com.processVisualisation.virtualKitchen.auth.event.UserDeletedEvent;
import com.processVisualisation.virtualKitchen.auth.event.UserLoggedInEvent;
import com.processVisualisation.virtualKitchen.auth.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.util.Map;

/** Reacts to account lifecycle events from auth: sign-ins are recorded, deleted accounts are erased. */
@Component
public class AnalyticsAccountListener {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsAccountListener.class);

    private final ProductEventService events;
    private final ConsentService consent;
    private final MongoTemplate mongo;

    public AnalyticsAccountListener(ProductEventService events, ConsentService consent, MongoTemplate mongo) {
        this.events = events;
        this.consent = consent;
        this.mongo = mongo;
    }

    @EventListener
    public void onLogin(UserLoggedInEvent event) {
        try {
            // Last sign-in is account/security metadata, kept regardless of analytics consent.
            mongo.updateFirst(Query.query(Criteria.where("_id").is(event.userId())),
                    Update.update("lastLoginAt", LocalDateTime.now()), User.class);
        } catch (RuntimeException e) {
            log.warn("event=last_login_update_failed userId={} reason=\"{}\"", event.userId(), e.getMessage());
        }
        ClientInfo client = ClientInfo.UNKNOWN;
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servlet) {
            client = ClientInfo.from(servlet.getRequest());
        }
        events.track(event.userId(), EventNames.USER_LOGGED_IN,
                event.method() == null ? Map.of() : Map.of("method", event.method()), client);
    }

    @EventListener
    public void onUserDeleted(UserDeletedEvent event) {
        try {
            events.deleteForUser(event.userId());
            consent.deleteCurrent(event.userId());
        } catch (RuntimeException e) {
            log.error("event=analytics_erasure_failed userId={} reason=\"{}\" action=\"delete user_events rows for "
                    + "this user by hand\"", event.userId(), e.getMessage());
        }
    }
}
