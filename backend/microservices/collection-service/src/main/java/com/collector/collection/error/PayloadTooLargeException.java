package com.collector.collection.error;

/** Le contenu envoyé dépasse la taille autorisée : 413. */
public class PayloadTooLargeException extends BusinessException {

    public PayloadTooLargeException(String message) {
        super(message);
    }
}
