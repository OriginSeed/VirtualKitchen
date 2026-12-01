package com.processVisualisation.virtualKitchen.ai.platform.credit;

import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * One reservation paying for several requests of the same kind (today: a narration run's steps, billed per batch of
 * steps). Opened with {@code ceil(expected / stepsPerCharge) x unitCost} reserved; each request reports back once;
 * when all have, it is settled to {@code ceil(charged / stepsPerCharge) x unitCost} and the rest is refunded.
 * Persisted so a bundle left open by a restart is settled by the stale-job reconciler.
 */
@Data
@Document(collection = "ai_credit_bundles")
public class CreditBundle {

    public enum Status { OPEN, SETTLED }

    @Id
    private String id;

    private Long userId;
    private AiCapability capability;
    private QualityLevel qualityLevel;
    private String modelKey;
    private ModelTier modelTier;

    /** Credits per charge unit (the level's price). */
    private int unitCost;
    private int stepsPerCharge;

    /** Requests this bundle pays for. */
    private int expected;
    /** Requests that reported back, and those of them that called a provider (artifact reuse is free). */
    private int finished;
    private int charged;

    private String reservationTransactionId;
    private int reservedCredits;
    private Integer consumedCredits;

    @Indexed
    private Status status;
    @Indexed
    private Instant createdAt;
    private Instant settledAt;

    /** The reservation this bundle holds, for {@link CreditService#settle}. */
    public CreditReservation reservation() {
        return new CreditReservation(reservationTransactionId, reservedCredits, capability, modelKey, modelTier,
                qualityLevel);
    }

    /** Credits {@code requests} provider calls cost: whole charge units, rounded up; one unit when stepsPerCharge is 0. */
    public static int creditsFor(int requests, int stepsPerCharge, int unitCost) {
        if (requests <= 0) {
            return 0;
        }
        if (stepsPerCharge <= 0) {
            return unitCost;
        }
        int perCharge = Math.max(1, stepsPerCharge);
        return ((requests + perCharge - 1) / perCharge) * unitCost;
    }
}
