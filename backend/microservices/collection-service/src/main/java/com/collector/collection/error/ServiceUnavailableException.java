package com.collector.collection.error;

/** Un service dont dépend l'opération ne répond pas, la demande peut être rejouée : 503. */
public class ServiceUnavailableException extends BusinessException {

    public ServiceUnavailableException(String message) {
        super(message);
    }
}
