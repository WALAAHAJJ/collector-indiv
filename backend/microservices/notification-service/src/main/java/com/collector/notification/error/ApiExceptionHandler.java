package com.collector.notification.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Traduit les erreurs métier en réponses HTTP, à un seul endroit : les services et les contrôleurs lèvent
 * des exceptions métier et ne choisissent jamais un code HTTP eux-mêmes. Les autres erreurs (validation,
 * accès refusé par la sécurité, erreurs inattendues) gardent le traitement par défaut de Spring.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiError> notFound(NotFoundException exception) {
        return reply(HttpStatus.NOT_FOUND, exception);
    }

    @ExceptionHandler(InvalidTokenException.class)
    public ResponseEntity<ApiError> invalidToken(InvalidTokenException exception) {
        return reply(HttpStatus.UNAUTHORIZED, exception);
    }

    private ResponseEntity<ApiError> reply(HttpStatus status, Exception exception) {
        return ResponseEntity.status(status).body(new ApiError(status.value(), status.getReasonPhrase(), exception.getMessage()));
    }
}
