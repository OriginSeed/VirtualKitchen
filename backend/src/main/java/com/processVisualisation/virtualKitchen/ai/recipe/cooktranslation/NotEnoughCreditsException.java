package com.processVisualisation.virtualKitchen.ai.recipe.cooktranslation;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** The words and the voice together cost more than the owner has. Nothing was made or charged. */
public class NotEnoughCreditsException extends ApiException {

    public NotEnoughCreditsException(int needed, int available) {
        super("This needs " + credits(needed) + " and you have " + available + ".",
                HttpStatus.PAYMENT_REQUIRED, "Not enough credits", Outcome.REJECTED);
    }

    private static String credits(int count) {
        return count + (count == 1 ? " credit" : " credits");
    }
}
