package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import com.processVisualisation.virtualKitchen.common.web.UserFacingErrors;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;

/** Tells a failure that costs a dish its retry from one that only means "not now". */
final class StarterFailures {

    private StarterFailures() {
    }

    /** A full queue, a database that can't be reached, or a recipe somebody just changed: look again later. */
    static boolean isTemporary(Throwable error) {
        if (error instanceof ApiException api) {
            int status = api.getStatus().value();
            return status == 409 || status == 429 || status == 503;
        }
        return error instanceof TransientDataAccessException || error instanceof RecoverableDataAccessException
                || error instanceof DataAccessResourceFailureException;
    }

    /** The reason shown to the admin. */
    static String reason(Throwable error) {
        String message = error instanceof ApiException api ? api.getClientMessage() : error.getMessage();
        String shown = UserFacingErrors.forJob(message);
        return shown == null || shown.isBlank() ? UserFacingErrors.GENERIC : shown;
    }
}
