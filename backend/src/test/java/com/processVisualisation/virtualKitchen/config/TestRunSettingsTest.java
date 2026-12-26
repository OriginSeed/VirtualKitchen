package com.processVisualisation.virtualKitchen.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.core.env.Environment;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The settings in {@code src/test/resources/config} win over the application's own (no beans are started here). */
@SpringJUnitConfig(initializers = ConfigDataApplicationContextInitializer.class)
class TestRunSettingsTest {

    @Autowired
    private Environment environment;

    @Test
    void aTestThatStartsTheApplicationNeverEndsARunningBackendsJobs() {
        assertEquals("false", environment.getProperty("app.jobs.fail-interrupted-at-startup"));
    }
}
