package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** A starter run can't do what was asked: another one is going on (409), or the request can't be right (400). */
public class StarterRecipeException extends ApiException {

    private StarterRecipeException(HttpStatus status, String message, Outcome outcome) {
        super(message, status, null, outcome);
    }

    static StarterRecipeException conflict(String message) {
        return new StarterRecipeException(HttpStatus.CONFLICT, message, Outcome.REJECTED);
    }

    static StarterRecipeException badRequest(String message) {
        return new StarterRecipeException(HttpStatus.BAD_REQUEST, message, Outcome.CLIENT_ERROR);
    }
}
