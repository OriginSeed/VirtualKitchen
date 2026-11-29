package com.processVisualisation.virtualKitchen.billing.dto;

import com.processVisualisation.virtualKitchen.billing.CreditPack;
import com.processVisualisation.virtualKitchen.billing.CreditPurchase;
import com.processVisualisation.virtualKitchen.billing.CreditPurchaseStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Request and response bodies of the credit purchase API. */
public final class BillingDtos {

    private BillingDtos() {
    }

    /** Ids are short ASCII tokens; anything else is rejected before it reaches a query or a gateway call. */
    private static final String TOKEN = "^[A-Za-z0-9_\\-]{1,64}$";

    public record PackResponse(String id, String label, int credits, long pricePaise) {
        public static PackResponse of(CreditPack pack) {
            return new PackResponse(pack.id(), pack.label(), pack.credits(), pack.pricePaise());
        }
    }

    /** {@code enabled} is false when the server has no gateway keys; the page then hides buying. */
    public record PacksResponse(boolean enabled, String currency, List<PackResponse> packs) {
    }

    /** Only a pack id: the price is always the server's. */
    public record CreateOrderRequest(@NotBlank @Pattern(regexp = TOKEN) String packId) {
    }

    /**
     * What the browser needs to open Razorpay Checkout. {@code keyId} is the public key id, never the secret.
     */
    public record CreateOrderResponse(String purchaseId, String orderId, long amountPaise, String currency,
                                      String keyId, String merchantName, String packLabel, int credits) {
    }

    /** The three values Razorpay Checkout hands to its success handler. */
    public record VerifyPaymentRequest(
            @NotBlank @Pattern(regexp = TOKEN) String razorpayOrderId,
            @NotBlank @Pattern(regexp = TOKEN) String razorpayPaymentId,
            @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Fa-f0-9]+$") String razorpaySignature) {
    }

    public record PurchaseResponse(String id, String packId, String packLabel, int credits, long amountPaise,
                                   String currency, CreditPurchaseStatus status, long refundedPaise,
                                   int reversedCredits, Instant createdAt, Instant creditedAt) {
        public static PurchaseResponse of(CreditPurchase p) {
            return new PurchaseResponse(p.getId(), p.getPackId(), p.getPackLabel(), p.getCredits(),
                    p.getAmountPaise(), p.getCurrency(), p.getStatus(), p.getRefundedPaise(), p.getReversedCredits(),
                    p.getCreatedAt(), p.getCreditedAt());
        }
    }

    /** The verified purchase and the balance after it. */
    public record VerifyPaymentResponse(PurchaseResponse purchase, int availableBalance) {
    }

    /** Support view: adds the user and Razorpay ids. */
    public record AdminPurchaseResponse(String id, Long userId, String packId, int credits, long amountPaise,
                                        CreditPurchaseStatus status, String razorpayOrderId,
                                        String razorpayPaymentId, long refundedPaise, int reversedCredits,
                                        Instant createdAt, Instant paidAt, Instant creditedAt) {
        public static AdminPurchaseResponse of(CreditPurchase p) {
            return new AdminPurchaseResponse(p.getId(), p.getUserId(), p.getPackId(), p.getCredits(),
                    p.getAmountPaise(), p.getStatus(), p.getRazorpayOrderId(), p.getRazorpayPaymentId(),
                    p.getRefundedPaise(), p.getReversedCredits(), p.getCreatedAt(), p.getPaidAt(), p.getCreditedAt());
        }
    }
}
