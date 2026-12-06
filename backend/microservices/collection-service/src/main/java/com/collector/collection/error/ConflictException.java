package com.collector.collection.error;

/** L'opération est incompatible avec l'état actuel de la ressource : 409. */
public class ConflictException extends BusinessException {

    public ConflictException(String message) {
        super(message);
    }
}
