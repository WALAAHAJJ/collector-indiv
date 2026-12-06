package com.collector.notification.error;

/**
 * Racine des erreurs métier : une règle de gestion n'est pas respectée. Les services lèvent une
 * sous-classe, sans connaître HTTP ; {@link ApiExceptionHandler} choisit le code de la réponse.
 */
public abstract class BusinessException extends RuntimeException {

    protected BusinessException(String message) {
        super(message);
    }
}
