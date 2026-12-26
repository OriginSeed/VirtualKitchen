package com.processVisualisation.virtualKitchen.admin.starter;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Binds {@code app.starter-recipes.*} (config/jobs.properties). */
@Data
@Component
@ConfigurationProperties(prefix = "app.starter-recipes")
public class StarterRecipeProperties {

    /** Off: no run can be started and none is moved on. */
    private boolean enabled = true;
    /** Recipes of a run in progress at the same time; the thread pools behind them queue the work. */
    private int atOnce = 100;
    private int maxPerRun = 100;
    private long tickMs = 5_000;
    /** Recipe texts written at the same time. */
    private int writingThreads = 4;
}
