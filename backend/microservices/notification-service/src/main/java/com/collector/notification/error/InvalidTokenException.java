package com.collector.notification.error;

/** Le jeton de connexion ne permet pas d'identifier l'utilisateur : 401. */
public class InvalidTokenException extends BusinessException {

    public InvalidTokenException(String message) {
        super(message);
    }
}
