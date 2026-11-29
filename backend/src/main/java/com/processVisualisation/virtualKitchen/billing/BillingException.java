package com.processVisualisation.virtualKitchen.billing;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import com.processVisualisation.virtualKitchen.common.web.ErrorCode;
import org.springframework.http.HttpStatus;

/** Credit purchase failures that end a request; the message is written for users and never carries gateway detail. */
public class BillingException extends ApiException {

    private final ErrorCode code;

    private BillingException(String message, Throwable cause, HttpStatus status, String error, Outcome outcome,
                             ErrorCode code) {
        super(message, cause, status, error, outcome);
        this.code = code;
    }

    /** Buying credits is switched off (no Razorpay keys). */
    public static BillingException disabled() {
        return new BillingException("Buying credits isn't available right now.", null,
                HttpStatus.SERVICE_UNAVAILABLE, "Billing Disabled", Outcome.REJECTED, ErrorCode.BILLING_DISABLED);
    }

    /** Razorpay failed or timed out. The cause (logged, never sent) holds the gateway's detail. */
    public static BillingException gatewayUnavailable(Throwable cause) {
        return new BillingException("The payment service is unavailable. Please try again in a moment.", cause,
                HttpStatus.BAD_GATEWAY, "Payment Service Unavailable", Outcome.UPSTREAM_FAILURE,
                ErrorCode.PAYMENT_UNAVAILABLE);
    }

    /** The payment could not be verified. {@code reason} is for logs only. */
    public static BillingException notVerified(String reason) {
        return new BillingException("We couldn't verify this payment. If you were charged, your credits will be "
                + "added automatically within a few minutes.", new IllegalStateException(reason),
                HttpStatus.BAD_REQUEST, "Payment Not Verified", Outcome.REJECTED, ErrorCode.PAYMENT_NOT_VERIFIED);
    }

    public static BillingException unknownPack() {
        return new BillingException("That credit pack isn't available.", null, HttpStatus.BAD_REQUEST, null,
                Outcome.CLIENT_ERROR, ErrorCode.VALIDATION_FAILED);
    }

    public static BillingException tooManyOpenOrders() {
        return new BillingException("Too many unfinished purchases. Please complete or wait for one to expire, "
                + "then try again.", null, HttpStatus.TOO_MANY_REQUESTS, null, Outcome.REJECTED,
                ErrorCode.RATE_LIMITED);
    }

    @Override
    public ErrorCode getCode() {
        return code;
    }
}
