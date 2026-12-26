package com.processVisualisation.virtualKitchen.ai.recipe;

import com.processVisualisation.virtualKitchen.ai.recipe.narration.model.StepNarration;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.model.StepNarrationStatus;
import com.processVisualisation.virtualKitchen.common.logging.LogScope;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditReservation;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestJob;
import com.processVisualisation.virtualKitchen.ai.platform.queue.AiRequestStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.model.RecipeProcessGenerationJobStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.RecipeStoryboard;
import com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.StoryboardStatus;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.model.VisualizationJob;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.model.VisualizationJobStatus;
import com.processVisualisation.virtualKitchen.common.logging.MdcKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Fails background jobs that no live worker is driving any more, so they stop blocking the UI.
 * <p>
 * Generation and visualization jobs run on in-memory thread pools; if the JVM stops mid-job, the
 * job document stays QUEUED/IN_PROGRESS forever, keeps its {@code activeKey} (which blocks a new
 * start for the same recipe/process), and a polling client spins on it indefinitely. Likewise an
 * {@link AiRequestJob} left PROCESSING keeps its reserved credits held until the monthly reset.
 * <p>
 * A job counts as stale once it hasn't been written for longer than the configured threshold,
 * which sits well above every AI call timeout: live jobs touch {@code updatedAt} on every stage
 * change or finished step. Runs once at startup and then periodically. Safe on multiple
 * instances: every transition is conditional on the job still being active and still stale,
 * and credits are released only by the instance whose {@code findAndModify} claimed the request.
 * <p>
 * At startup, everything written before this process started was left by the one before it, so with
 * {@code app.jobs.fail-interrupted-at-startup} it is ended at once instead of after the threshold:
 * the user can try again right after a restart. Switch that off when several instances share the database
 * (another instance's live jobs would be ended too).
 */
@Component
public class StaleJobReconciler {

    private static final Logger log = LoggerFactory.getLogger(StaleJobReconciler.class);

    static final String INTERRUPTED_MESSAGE = "This job was interrupted before it finished. Please try again.";

    private final MongoTemplate mongoTemplate;
    private final CreditService creditService;
    private final Duration jobStaleAfter;
    private final Duration queuedStaleAfter;
    private final Duration aiRequestStaleAfter;

    public StaleJobReconciler(
            MongoTemplate mongoTemplate,
            CreditService creditService,
            @Value("${app.jobs.stale-after-ms:900000}") long jobStaleAfterMs,
            @Value("${app.jobs.queued-stale-after-ms:3600000}") long queuedStaleAfterMs,
            @Value("${app.jobs.ai-request-stale-after-ms:3600000}") long aiRequestStaleAfterMs) {
        this.mongoTemplate = mongoTemplate;
        this.creditService = creditService;
        this.jobStaleAfter = Duration.ofMillis(jobStaleAfterMs);
        this.queuedStaleAfter = Duration.ofMillis(Math.max(queuedStaleAfterMs, jobStaleAfterMs));
        this.aiRequestStaleAfter = Duration.ofMillis(aiRequestStaleAfterMs);
    }

    private boolean failInterruptedAtStartup;

    @Value("${app.jobs.fail-interrupted-at-startup:false}")
    void setFailInterruptedAtStartup(boolean failInterruptedAtStartup) {
        this.failInterruptedAtStartup = failInterruptedAtStartup;
    }

    /** Everything last written before these moments is no longer driven by anyone. */
    private record Cutoffs(Instant running, Instant queued, Instant aiRequests) {
    }

    private Cutoffs stale(Instant now) {
        return new Cutoffs(now.minus(jobStaleAfter), now.minus(queuedStaleAfter), now.minus(aiRequestStaleAfter));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (failInterruptedAtStartup) {
            endInterrupted(Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime()));
        }
        reconcile();
    }

    /** Ends what the previous process was doing when it stopped. */
    void endInterrupted(Instant startedAt) {
        sweep(Instant.now(), new Cutoffs(startedAt, startedAt, startedAt));
        try {
            // Voice being made: the step can be asked for again at once instead of when its claim runs out.
            long freed = mongoTemplate.updateMulti(Query.query(where("status").is(StepNarrationStatus.GENERATING)
                            .and("updatedAt").lt(startedAt)), new Update().set("leaseUntil", startedAt),
                    StepNarration.class).getModifiedCount();
            if (freed > 0) {
                log.warn("event=interrupted_narrations_freed count={}", freed);
            }
        } catch (RuntimeException e) {
            log.warn("event=interrupted_narrations_not_freed error={}", e.toString());
        }
    }

    @Scheduled(
            fixedDelayString = "${app.jobs.reconciler.fixed-delay-ms:300000}",
            initialDelayString = "${app.jobs.reconciler.fixed-delay-ms:300000}")
    public void reconcile() {
        Instant now = Instant.now();
        sweep(now, stale(now));
    }

    private void sweep(Instant now, Cutoffs cutoffs) {
        // Scheduler threads have no request ID; a per-sweep job ID groups this sweep's log lines instead.
        try (LogScope ignored = LogScope.with(MdcKeys.AREA, "system", MdcKeys.ACTION, "scheduled.stale_job_sweep", MdcKeys.JOB_ID,
                "stale-job-sweep-" + Long.toHexString(System.currentTimeMillis()))) {
            step("generation_jobs", () -> failStaleGenerationJobs(now, cutoffs));
            step("visualization_jobs", () -> failStaleVisualizationJobs(now, cutoffs));
            step("storyboards", () -> failStaleStoryboards(now, cutoffs));
            step("step_fixes", () -> failStaleStepFixes(now, cutoffs));
            step("ai_requests", () -> failStaleAiRequests(now, cutoffs));
            step("credit_bundles", () -> settleStaleCreditBundles(cutoffs));
            step("credit_holds", () -> releaseAbandonedCredits(now));
        }
    }

    /** Runs one part of the sweep; when it fails the others still run, and the next sweep tries it again. */
    private static void step(String what, Runnable part) {
        try {
            part.run();
        } catch (Exception e) {
            log.warn("event=stale_job_sweep_failed part={} error={}", what, e.toString());
        }
    }

    /** Hands back credits still held long after any request or bundle of theirs could be running. */
    private void releaseAbandonedCredits(Instant now) {
        int released = creditService.releaseAbandoned(now.minus(aiRequestStaleAfter.multipliedBy(2)), reservationId ->
                (creditBundles != null && creditBundles.holds(reservationId))
                        || mongoTemplate.exists(Query.query(where("creditTransactionId").is(reservationId)
                        .and("status").in(AiRequestStatus.QUEUED, AiRequestStatus.PROCESSING)), AiRequestJob.class));
        if (released > 0) {
            log.warn("event=abandoned_credit_holds_released count={}", released);
        }
    }

    private long failStaleGenerationJobs(Instant now, Cutoffs cutoffs) {
        Query stale = staleJobs(RecipeProcessGenerationJobStatus.QUEUED, RecipeProcessGenerationJobStatus.IN_PROGRESS, cutoffs);
        long failed = mongoTemplate.updateMulti(stale, interruptedUpdate(RecipeProcessGenerationJobStatus.FAILED, now),
                RecipeProcessGenerationJob.class).getModifiedCount();
        if (failed > 0) {
            log.warn("event=stale_generation_jobs_failed count={}", failed);
        }
        return failed;
    }

    private long failStaleVisualizationJobs(Instant now, Cutoffs cutoffs) {
        Query stale = staleJobs(VisualizationJobStatus.QUEUED, VisualizationJobStatus.IN_PROGRESS, cutoffs);
        long failed = mongoTemplate.updateMulti(stale, interruptedUpdate(VisualizationJobStatus.FAILED, now),
                VisualizationJob.class).getModifiedCount();
        if (failed > 0) {
            log.warn("event=stale_visualization_jobs_failed count={}", failed);
        }
        return failed;
    }

    private long failStaleStoryboards(Instant now, Cutoffs cutoffs) {
        Query stale = staleJobs(StoryboardStatus.QUEUED, StoryboardStatus.IN_PROGRESS, cutoffs);
        long failed = mongoTemplate.updateMulti(stale, interruptedUpdate(StoryboardStatus.FAILED, now),
                RecipeStoryboard.class).getModifiedCount();
        if (failed > 0) {
            log.warn("event=stale_storyboards_failed count={}", failed);
        }
        return failed;
    }

    private long failStaleStepFixes(Instant now, Cutoffs cutoffs) {
        Query stale = staleJobs(StoryboardStatus.QUEUED, StoryboardStatus.IN_PROGRESS, cutoffs);
        long failed = mongoTemplate.updateMulti(stale, interruptedUpdate(StoryboardStatus.FAILED, now),
                com.processVisualisation.virtualKitchen.ai.recipe.storyboard.model.StoryboardStepFix.class).getModifiedCount();
        if (failed > 0) {
            log.warn("event=stale_step_fixes_failed count={}", failed);
        }
        return failed;
    }

    /** Null in tests that don't wire batch billing. */
    private com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundleService creditBundles;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setCreditBundles(com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundleService creditBundles) {
        this.creditBundles = creditBundles;
    }

    /**
     * Settles batch charges whose requests never all reported back (a restart mid-run): what was generated is kept,
     * the rest refunded.
     */
    private int settleStaleCreditBundles(Cutoffs cutoffs) {
        if (creditBundles == null) {
            return 0;
        }
        int settled = creditBundles.settleStale(cutoffs.aiRequests());
        if (settled > 0) {
            log.warn("event=stale_credit_bundles_settled count={}", settled);
        }
        return settled;
    }

    /**
     * Claims stale requests one at a time so each one's credit reservation is released exactly
     * once, by whichever instance's {@code findAndModify} flipped it out of its active status.
     */
    private int failStaleAiRequests(Instant now, Cutoffs cutoffs) {
        Instant cutoff = cutoffs.aiRequests();
        Query stale = Query.query(new Criteria().orOperator(
                where("status").is(AiRequestStatus.PROCESSING).and("startedAt").lt(cutoff),
                where("status").is(AiRequestStatus.QUEUED).and("queuedAt").lt(cutoff)));
        Update update = new Update()
                .set("status", AiRequestStatus.FAILED)
                .set("errorMessage", INTERRUPTED_MESSAGE)
                .set("completedAt", now);

        int failed = 0;
        AiRequestJob claimed;
        // Returns the pre-update document, so its status says whether a reservation was held.
        while ((claimed = mongoTemplate.findAndModify(stale, update, FindAndModifyOptions.options().returnNew(false), AiRequestJob.class)) != null) {
            failed++;
            if (claimed.getStatus() == AiRequestStatus.PROCESSING && claimed.getCreditCost() > 0) {
                creditService.release(claimed.getUserId(),
                        new CreditReservation(claimed.getCreditTransactionId(), claimed.getCreditCost(),
                                claimed.getCapability(), claimed.getResolvedModelKey(), claimed.getResolvedTier(),
                                claimed.getServedLevel()),
                        claimed.getId(), claimed.getUsage());
            }
            log.warn("event=stale_ai_request_failed aiRequestId={} previousStatus={} creditsReleased={}",
                    claimed.getId(), claimed.getStatus(),
                    claimed.getStatus() == AiRequestStatus.PROCESSING ? claimed.getCreditCost() : 0);
        }
        return failed;
    }

    /**
     * Jobs no live worker is driving: running ones not written for {@code app.jobs.stale-after-ms}, and queued ones
     * not picked up for the longer {@code app.jobs.queued-stale-after-ms}. A queued job only waits for a free thread
     * (it touches nothing until then), so it gets more time; when it is finally picked up, the worker's claim sees it
     * is no longer QUEUED and stops without spending anything.
     */
    private static Query staleJobs(Enum<?> queued, Enum<?> inProgress, Cutoffs cutoffs) {
        return Query.query(new Criteria().orOperator(
                where("status").is(inProgress).and("updatedAt").lt(cutoffs.running()),
                where("status").is(queued).and("updatedAt").lt(cutoffs.queued())));
    }

    private static Update interruptedUpdate(Enum<?> failedStatus, Instant now) {
        return new Update()
                .set("status", failedStatus)
                .set("errorMessage", INTERRUPTED_MESSAGE)
                .set("completedAt", now)
                .set("updatedAt", now)
                .unset("activeKey");
    }
}
