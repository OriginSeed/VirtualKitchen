package com.processVisualisation.virtualKitchen.common.config;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures the {@link MongoClient} bean used to connect to the
 * application's MongoDB instance. The connection URI is read from the
 * {@code spring.data.mongodb.uri} property, falling back to a local,
 * credential-free MongoDB when the property is not set. The URI is never
 * logged, since it normally carries the database username and password.
 */
@Configuration
public class MongoConfig {

    @Value("${spring.data.mongodb.uri:mongodb://localhost:27017/virtualKitchen}")
    private String mongoUri;

    /**
     * Creates the {@link MongoClient} used by the application to connect to
     * MongoDB, using the URI resolved into {@link #mongoUri}.
     * <p>
     * Building the client here means Spring applies no settings customizers to it, so the application's own two are
     * applied by hand: the pool and timeout settings, and the read/write counter. Only those two, by name: Spring
     * registers one of its own that sets the address from {@code spring.mongodb.uri}, which this application doesn't
     * use, and that would point the client at a local server.
     *
     * @return a {@link MongoClient} connected to the configured MongoDB instance
     */
    @Bean
    public MongoClient mongoClient(
            @Qualifier("poolAndTimeoutSettings") MongoClientSettingsBuilderCustomizer poolAndTimeoutSettings,
            @Qualifier("usageCountingCommandListener") MongoClientSettingsBuilderCustomizer usageCountingCommandListener) {
        return MongoClients.create(settings(mongoUri, poolAndTimeoutSettings, usageCountingCommandListener));
    }

    /** The URI's settings with {@code customizers} applied on top, in order. */
    static MongoClientSettings settings(String uri, MongoClientSettingsBuilderCustomizer... customizers) {
        MongoClientSettings.Builder builder = MongoClientSettings.builder().applyConnectionString(new ConnectionString(uri));
        for (MongoClientSettingsBuilderCustomizer customizer : customizers) {
            customizer.customize(builder);
        }
        return builder.build();
    }
}
