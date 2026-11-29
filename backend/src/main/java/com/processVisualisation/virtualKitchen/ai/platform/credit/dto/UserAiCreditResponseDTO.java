package com.processVisualisation.virtualKitchen.ai.platform.credit.dto;

import lombok.Builder;
import lombok.Data;

/** Response payload for a user's current AI credit balance. */
@Data
@Builder
public class UserAiCreditResponseDTO {
    private Long userId;
    /** Spendable credits; negative only while a refunded or disputed purchase is being paid off. */
    private int availableBalance;
    /** Credits held by requests still running. */
    private int reservedBalance;
    /** Total credits ever bought. */
    private int lifetimePurchasedCredits;
}
