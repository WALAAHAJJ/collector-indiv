package com.collector.collection.error;

/** La demande est incorrecte (valeur inconnue, format non pris en charge) : 400. */
public class InvalidRequestException extends BusinessException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
