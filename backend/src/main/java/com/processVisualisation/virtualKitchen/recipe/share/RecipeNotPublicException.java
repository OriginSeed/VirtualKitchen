package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** Thrown when someone asks for a share link to a recipe that isn't public: only public recipes can be shared. */
public class RecipeNotPublicException extends ApiException {

    public RecipeNotPublicException() {
        super("Make this recipe public before sharing it.", HttpStatus.CONFLICT, null, Outcome.CLIENT_ERROR);
    }
}
