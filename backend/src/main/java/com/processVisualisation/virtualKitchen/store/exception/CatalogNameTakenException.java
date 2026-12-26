package com.processVisualisation.virtualKitchen.store.exception;

import com.processVisualisation.virtualKitchen.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** Adding or renaming a catalog item to a name another one has (409), whatever the capitals. */
public class CatalogNameTakenException extends ApiException {

    public CatalogNameTakenException(String name) {
        super("“" + name + "” is already in the list", HttpStatus.CONFLICT, null, Outcome.CLIENT_ERROR);
    }
}
