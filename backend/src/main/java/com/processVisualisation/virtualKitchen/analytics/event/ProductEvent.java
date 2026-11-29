package com.processVisualisation.virtualKitchen.analytics.event;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

/**
 * One product usage event (a user did something), stored in {@code user_events}. Only written for users who allowed
 * analytics. Holds no name, email, IP address or free text: just the user id, the event name, a few small
 * properties (ids, counts, choices) and coarse client info. Rows expire after about 13 months.
 */
@Data
@Document(collection = "user_events")
@CompoundIndexes({
        @CompoundIndex(name = "user_ts", def = "{'userId': 1, 'ts': -1}"),
        @CompoundIndex(name = "name_ts", def = "{'name': 1, 'ts': -1}")
})
public class ProductEvent {

    @Id
    private String id;

    private Long userId;

    /** {@code object.action}, e.g. {@code recipe.created}; one of {@link EventNames}. */
    private String name;

    private Map<String, Object> props;

    /** {@code server} (recorded by the backend) or {@code web} (sent by the browser). */
    private String source;

    /** Browser tab session id (web events only). */
    private String sessionId;

    /** {@code mobile}, {@code tablet} or {@code desktop}. */
    private String device;
    private String os;
    private String browser;

    /** Primary language tag from Accept-Language, e.g. {@code en}. */
    private String language;

    /** ISO country code from the CDN/proxy geo header, when present. The IP address itself is never stored. */
    private String country;

    @Indexed(name = "ts_ttl", expireAfter = "400d")
    private Instant ts;
}
