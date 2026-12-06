package com.collector.collection.error;

/** L'utilisateur est connecté mais n'a pas le droit d'effectuer l'opération : 403. */
public class ForbiddenException extends BusinessException {

    public ForbiddenException(String message) {
        super(message);
    }
}
