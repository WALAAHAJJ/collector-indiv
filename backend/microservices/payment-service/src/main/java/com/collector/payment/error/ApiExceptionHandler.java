package com.collector.payment.error;

import com.collector.payment.card.CardDeclinedException;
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

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiError> conflict(ConflictException exception) {
        return reply(HttpStatus.CONFLICT, exception);
    }

    /** 402 Payment Required : le code HTTP prévu pour un paiement qui n'aboutit pas (aucun argent n'a été prélevé). */
    @ExceptionHandler(CardDeclinedException.class)
    public ResponseEntity<ApiError> cardDeclined(CardDeclinedException exception) {
        return reply(HttpStatus.PAYMENT_REQUIRED, exception);
    }

    private ResponseEntity<ApiError> reply(HttpStatus status, Exception exception) {
        return ResponseEntity.status(status).body(new ApiError(status.value(), status.getReasonPhrase(), exception.getMessage()));
    }
}
