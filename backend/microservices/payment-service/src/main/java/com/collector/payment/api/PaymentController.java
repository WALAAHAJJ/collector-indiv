package com.collector.payment.api;

import com.collector.payment.api.dto.ChargeRequest;
import com.collector.payment.api.dto.PaymentResponse;
import com.collector.payment.card.CardDeclinedException;
import com.collector.payment.card.CardDetails;
import com.collector.payment.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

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

        try {
            return PaymentResponse.from(service.charge(request.payerId(), request.amount(), card));
        } catch (CardDeclinedException exception) {
            // 402 Payment Required : le code HTTP prévu pour un paiement qui n'aboutit pas.
            throw new ResponseStatusException(HttpStatusCode.valueOf(402), exception.getMessage());
        }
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
