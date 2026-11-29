package com.processVisualisation.virtualKitchen.billing;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.AdminPurchaseResponse;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.CreateOrderRequest;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.CreateOrderResponse;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.PackResponse;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.PacksResponse;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.PurchaseResponse;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.VerifyPaymentRequest;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.VerifyPaymentResponse;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Buying credit packs. Every endpoint acts as the signed-in user (from the JWT), and a purchase can only be read or
 * verified by the user who opened it. The browser never sends a price: it names a pack, and the server prices it.
 */
@RestController
public class BillingController {

    private final CreditPurchaseService purchases;
    private final CreditService credits;

    public BillingController(CreditPurchaseService purchases, CreditService credits) {
        this.purchases = purchases;
        this.credits = credits;
    }

    @GetMapping("/api/v1/billing/packs")
    public ApiResponse<PacksResponse> packs() {
        CurrentUser.requireUserId();
        List<PackResponse> packs = purchases.packs().stream().map(PackResponse::of).toList();
        return ok("Credit packs", new PacksResponse(purchases.enabled(), CreditPurchaseService.CURRENCY, packs));
    }

    @PostMapping("/api/v1/billing/orders")
    public ApiResponse<CreateOrderResponse> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        Long userId = CurrentUser.requireUserId();
        CreditPurchase purchase = purchases.createOrder(userId, request.packId());
        return ok("Order created", new CreateOrderResponse(purchase.getId(), purchase.getRazorpayOrderId(),
                purchase.getAmountPaise(), purchase.getCurrency(), purchases.publicKeyId(), purchases.merchantName(),
                purchase.getPackLabel(), purchase.getCredits()));
    }

    @PostMapping("/api/v1/billing/orders/{purchaseId}/verify")
    public ApiResponse<VerifyPaymentResponse> verify(@PathVariable String purchaseId,
                                                     @Valid @RequestBody VerifyPaymentRequest request) {
        Long userId = CurrentUser.requireUserId();
        CreditPurchase purchase = purchases.verifyCheckout(userId, purchaseId, request.razorpayOrderId(),
                request.razorpayPaymentId(), request.razorpaySignature());
        int balance = credits.getOrCreateAccount(userId).getAvailableBalance();
        return ok("Payment verified", new VerifyPaymentResponse(PurchaseResponse.of(purchase), balance));
    }

    @GetMapping("/api/v1/billing/purchases")
    public ApiResponse<List<PurchaseResponse>> history(@RequestParam(defaultValue = "20") int limit) {
        Long userId = CurrentUser.requireUserId();
        return ok("Purchases", purchases.history(userId, limit).stream().map(PurchaseResponse::of).toList());
    }

    @GetMapping("/api/v1/billing/purchases/{purchaseId}")
    public ApiResponse<PurchaseResponse> purchase(@PathVariable String purchaseId) {
        Long userId = CurrentUser.requireUserId();
        return ok("Purchase", PurchaseResponse.of(purchases.ownPurchase(userId, purchaseId)));
    }

    /** Support: recent purchases, optionally by status or user. Refunds are issued in the Razorpay dashboard. */
    @GetMapping("/api/v1/admin/billing/purchases")
    public ApiResponse<List<AdminPurchaseResponse>> adminPurchases(
            @RequestParam(required = false) CreditPurchaseStatus status,
            @RequestParam(required = false) Long userId,
            @RequestParam(defaultValue = "50") int limit) {
        CurrentUser.requireAdmin();
        return ok("Purchases", purchases.adminList(status, userId, limit).stream()
                .map(AdminPurchaseResponse::of).toList());
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return ApiResponse.<T>builder().success(true).message(message).data(data).timestamp(LocalDateTime.now())
                .build();
    }
}
