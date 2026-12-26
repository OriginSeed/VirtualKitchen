package com.processVisualisation.virtualKitchen.common.persistence;

import com.mongodb.MongoClientSettings;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class MongoClientTuningConfigTest {

    @Test
    void nothingWaitsForeverForTheDatabase() {
        MongoClientSettings.Builder builder = MongoClientSettings.builder();
        new MongoClientTuningConfig().poolAndTimeoutSettings(60_000, 10_000, 10_000, 5, 100, 600_000, 15_000).customize(builder);
        MongoClientSettings settings = builder.build();

        assertThat(settings.getSocketSettings().getReadTimeout(TimeUnit.SECONDS)).isEqualTo(60);
        assertThat(settings.getSocketSettings().getConnectTimeout(TimeUnit.SECONDS)).isEqualTo(10);
        assertThat(settings.getConnectionPoolSettings().getMaxWaitTime(TimeUnit.SECONDS)).isEqualTo(10);
        assertThat(settings.getConnectionPoolSettings().getMinSize()).isEqualTo(5);
        assertThat(settings.getClusterSettings().getServerSelectionTimeout(TimeUnit.SECONDS)).isEqualTo(15);
    }
}
