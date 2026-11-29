package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** A feedback report the service won't accept, with the reason the reporter sees. */
public class FeedbackRejectedException extends ApiException {

    private FeedbackRejectedException(String message, HttpStatus status) {
        super(message, status, null, Outcome.CLIENT_ERROR);
    }

    static FeedbackRejectedException tooMany() {
        return new FeedbackRejectedException(
                "You've sent a lot of feedback in the last hour. Please try again a little later.",
                HttpStatus.TOO_MANY_REQUESTS);
    }

    static FeedbackRejectedException screenshotTooLarge() {
        return new FeedbackRejectedException("Screenshots can be up to 2 MB.", HttpStatus.CONTENT_TOO_LARGE);
    }

    static FeedbackRejectedException notAnImage() {
        return new FeedbackRejectedException("Attach a PNG, JPEG or WebP image.", HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }
}
