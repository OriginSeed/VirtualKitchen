package com.processVisualisation.virtualKitchen.ai.nutrition;

import com.processVisualisation.virtualKitchen.common.logging.LogScope;
import com.processVisualisation.virtualKitchen.common.logging.MdcKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Safety net for ingredient nutrition estimates. Ingredients are normally estimated when a recipe first
 * uses them (see {@link IngredientNutritionService#onIngredientsMissing}); this periodic sweep only
 * re-queues the ones whose estimate failed (under the attempt limit) or stalled, in batches. It never
 * estimates the whole catalog. Billed to {@code app.nutrition.system-user-id}; without it, or with
 * {@code app.nutrition.backfill.enabled=false}, it does nothing.
 */
@Component
public class IngredientNutritionBackfillJob {

    private static final Logger log = LoggerFactory.getLogger(IngredientNutritionBackfillJob.class);

    private final IngredientNutritionService nutritionService;
    private final boolean enabled;
    private final int batchSize;
    private boolean warnedNoUser;

    public IngredientNutritionBackfillJob(
            IngredientNutritionService nutritionService,
            @Value("${app.nutrition.backfill.enabled:true}") boolean enabled,
            @Value("${app.nutrition.backfill.batch-size:40}") int batchSize) {
        this.nutritionService = nutritionService;
        this.enabled = enabled;
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${app.nutrition.backfill.fixed-delay-ms:600000}",
            initialDelayString = "${app.nutrition.backfill.initial-delay-ms:120000}")
    public void sweep() {
        if (!enabled) return;
        if (nutritionService.systemUserId() == null) {
            if (!warnedNoUser) {
                log.warn("event=ingredient_nutrition_estimates_disabled reason=no_system_user property=app.nutrition.system-user-id"
                        + " effect=\"new ingredients never get nutrition values\"");
                warnedNoUser = true;
            }
            return;
        }
        try (LogScope ignored = LogScope.with(MdcKeys.AREA, "system", MdcKeys.ACTION, "scheduled.ingredient_nutrition_retry",
                MdcKeys.JOB_ID, "nutrition-retry-" + Long.toHexString(System.currentTimeMillis()))) {
            int queued = nutritionService.requestRetries(null, batchSize);
            if (queued > 0) log.info("event=ingredient_nutrition_retries_queued count={}", queued);
        } catch (Exception e) {
            // Never let one bad sweep kill the schedule; the next run retries.
            log.warn("event=ingredient_nutrition_retry_sweep_failed error={}", e.toString());
        }
    }
}
