package com.collector.notification.error;

/** La ressource demandée n'existe pas (ou ne doit pas être révélée) : 404. */
public class NotFoundException extends BusinessException {

    public NotFoundException(String message) {
        super(message);
    }
}
