package com.processVisualisation.virtualKitchen.ai.platform.credit.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Admin request to manually adjust a user's available AI credit balance. */
@Data
public class GrantCreditsRequestDTO {

    /** Signed amount to add (positive) or deduct (negative) from the user's available balance. */
    @NotNull(message = "amount is required")
    @Min(value = -100_000, message = "Change at most 100,000 credits at a time")
    @Max(value = 100_000, message = "Change at most 100,000 credits at a time")
    private Integer amount;

    /** Chosen by the caller, the same when it sends the change again: the change is then made only once. May be null. */
    @Size(max = 64, message = "requestId is too long")
    private String requestId;
}
