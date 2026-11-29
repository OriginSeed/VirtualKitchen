package com.processVisualisation.virtualKitchen.billing;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Razorpay's webhook endpoint. It is the only billing endpoint open without a JWT ({@code SecurityConfig}); the
 * HMAC signature over the raw body is what authenticates it, so the body is read here byte for byte rather than
 * through a JSON converter (re-serialising would change the bytes and break the signature).
 * <p>
 * Answers: 200 once handled (or a known duplicate / an event we don't use), 400 for a bad signature or body, 413 for
 * an oversized body, 500 when processing failed — Razorpay then redelivers.
 */
@RestController
public class RazorpayWebhookController {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookController.class);

    public static final String PATH = "/api/v1/billing/webhooks/razorpay";
    /** Razorpay payloads are a few KB; anything near this is not from Razorpay. */
    static final int MAX_BODY_BYTES = 1024 * 1024;

    private final RazorpayWebhookService webhooks;

    public RazorpayWebhookController(RazorpayWebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping(PATH)
    public ResponseEntity<Void> receive(HttpServletRequest request) {
        String body;
        try {
            body = readLimited(request);
        } catch (BodyTooLargeException e) {
            log.warn("event=billing_webhook_rejected reason=body_too_large");
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        } catch (IOException e) {
            return ResponseEntity.badRequest().build();
        }

        RazorpayWebhookService.Result result;
        try {
            result = webhooks.handle(body, request.getHeader("X-Razorpay-Signature"),
                    request.getHeader("x-razorpay-event-id"));
        } catch (RuntimeException e) {
            log.error("event=billing_webhook_failed errorType={} error=\"{}\"", e.getClass().getSimpleName(),
                    e.getMessage(), e);
            return ResponseEntity.internalServerError().build();
        }
        return result == RazorpayWebhookService.Result.REJECTED
                ? ResponseEntity.badRequest().build()
                : ResponseEntity.ok().build();
    }

    private static String readLimited(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            throw new BodyTooLargeException();
        }
        try (InputStream in = request.getInputStream()) {
            byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) {
                throw new BodyTooLargeException();
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static final class BodyTooLargeException extends IOException {
    }
}
