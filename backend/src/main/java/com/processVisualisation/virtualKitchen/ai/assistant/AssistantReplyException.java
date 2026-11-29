package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** The model gave no usable reply, even after the retry. Answered with HTTP 422; the client may send again. */
public class AssistantReplyException extends ApiException {

    public AssistantReplyException(String message) {
        super(message, HttpStatus.UNPROCESSABLE_ENTITY, "Assistant Reply Failed", Outcome.REJECTED);
    }
}
