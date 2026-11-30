package com.processVisualisation.virtualKitchen.ai.provider.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an AI provider rejects a request due to invalid or missing
 * credentials, typically in response to an HTTP 401 or 403 status returned
 * by the provider's API.
 *
 * <p>This is the server's own key being refused, not the user's session, so it is answered with 502 Bad Gateway.
 * Answering 401 would tell the frontend the user's session expired and sign them out.
 */
public class AiAuthenticationException extends AiClientException {

    /**
     * Creates the exception with a descriptive message and no cause.
     *
     * @param message a message describing the failure
     */
    public AiAuthenticationException(String message) {
        super(message, null, HttpStatus.BAD_GATEWAY, "AI Authentication Failed");
    }

    /**
     * Creates the exception with a descriptive message and the underlying
     * cause.
     *
     * @param message a message describing the failure
     * @param cause the underlying exception that caused this failure
     */
    public AiAuthenticationException(String message, Throwable cause) {
        super(message, cause, HttpStatus.BAD_GATEWAY, "AI Authentication Failed");
    }
}
