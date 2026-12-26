package com.processVisualisation.virtualKitchen.common.config;

import com.mongodb.MongoClientSettings;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** The client is built by hand, so the application's own settings have to be applied by hand too. */
class MongoConfigTest {

    @Test
    void theApplicationsSettingsWinOverTheConnectionString() {
        MongoClientSettingsBuilderCustomizer timeouts = builder -> builder
                .applyToSocketSettings(socket -> socket.readTimeout(60, TimeUnit.SECONDS))
                .applyToClusterSettings(cluster -> cluster.serverSelectionTimeout(15, TimeUnit.SECONDS));

        MongoClientSettings settings = MongoConfig.settings(
                "mongodb://db.example.test:27017/kitchen?serverSelectionTimeoutMS=30000&maxPoolSize=7", timeouts);

        assertThat(settings.getSocketSettings().getReadTimeout(TimeUnit.SECONDS)).isEqualTo(60);
        assertThat(settings.getClusterSettings().getServerSelectionTimeout(TimeUnit.SECONDS)).isEqualTo(15);
        assertThat(settings.getConnectionPoolSettings().getMaxSize()).isEqualTo(7);
        assertThat(settings.getClusterSettings().getHosts()).hasSize(1)
                .allMatch(host -> host.getHost().equals("db.example.test"));
    }

    @Test
    void onlyTheTwoSettingsOfThisApplicationAreInjected() {
        // Spring's own customizer sets the address from spring.mongodb.uri (a local server by default): injecting
        // every customizer would silently connect the app to another database.
        Method method = Arrays.stream(MongoConfig.class.getMethods())
                .filter(candidate -> candidate.getName().equals("mongoClient")).findFirst().orElseThrow();
        List<String> names = Arrays.stream(method.getParameters())
                .map((Parameter parameter) -> parameter.getAnnotation(Qualifier.class).value()).toList();
        assertThat(names).containsExactly("poolAndTimeoutSettings", "usageCountingCommandListener");
    }
}
