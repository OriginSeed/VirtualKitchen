package com.processVisualisation.virtualKitchen.store.model;

import lombok.Data;

import java.time.Instant;

/**
 * Average nutrition of an {@link Ingredient}, per 100 g of its raw, edible portion (the form a recipe
 * weighs it in). Recipe nutrition is derived by scaling these values by each recipe line's weight.
 * <p>
 * Values come from an AI estimate ({@link Source#AI}, filled in by the background enrichment job) or
 * are entered by an admin ({@link Source#MANUAL}); the AI never overwrites a manual entry. Every value
 * is nullable: a {@link Status#PENDING} or {@link Status#FAILED} entry carries no usable values.
 */
@Data
public class IngredientNutrition {

    public enum Source { AI, MANUAL }

    public enum Status { PENDING, READY, FAILED }

    private Double kcal;
    private Double proteinG;
    private Double carbsG;
    private Double fatG;
    private Double fiberG;
    private Double sodiumMg;

    private Source source;
    /** The estimator's own confidence, 0..1 (always 1 for a manual entry). */
    private Double confidence;
    /** The model key that produced an AI estimate. */
    private String model;
    private Instant generatedAt;

    private Status status;
    private String failureReason;
    private int attempts;

    /** Lease of the enrichment run that currently owns this entry; every write is conditional on it. */
    private String claimToken;
    private Instant claimedAt;

    public boolean isReady() {
        return status == Status.READY && kcal != null;
    }
}
