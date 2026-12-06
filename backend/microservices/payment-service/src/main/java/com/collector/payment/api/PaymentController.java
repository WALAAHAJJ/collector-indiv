package com.collector.payment.api;

import com.collector.payment.api.dto.ChargeRequest;
import com.collector.payment.api.dto.PaymentResponse;
import com.collector.payment.card.CardDetails;
import com.collector.payment.error.ConflictException;
import com.collector.payment.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Appelé uniquement par collection-service (jeton de service vérifié dans {@code SecurityConfig}).
 * Le service de commandes a déjà authentifié l'acheteur et contrôlé ses droits : il indique le payeur dans la demande.
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentResponse charge(@Valid @RequestBody ChargeRequest request) {
        CardDetails card = new CardDetails(request.cardNumber(), request.cardHolder(), request.expiry(), request.cvc());

        // Une carte refusée (CardDeclinedException) remonte telle quelle : ApiExceptionHandler la traduit en 402.
        try {
            return PaymentResponse.from(service.charge(request.payerId(), request.amount(), card, request.idempotencyKey()));
        } catch (DataIntegrityViolationException exception) {
            // Deux envois simultanés de la même demande : le second est refusé, il pourra être rejoué.
            throw new ConflictException("Cette demande de paiement est déjà en cours.");
        }
    }

    /** Paiements acceptés avant une date : collection-service les compare à ses commandes. */
    @GetMapping
    public List<PaymentResponse> succeededBefore(@RequestParam("succeededBefore") Instant before) {
        return service.succeededBefore(before).stream().map(PaymentResponse::from).toList();
    }

    @GetMapping("/{id}")
    public PaymentResponse get(@PathVariable UUID id) {
        return PaymentResponse.from(service.get(id));
    }

    @PostMapping("/{id}/refund")
    public PaymentResponse refund(@PathVariable UUID id) {
        return PaymentResponse.from(service.refund(id));
    }
}
