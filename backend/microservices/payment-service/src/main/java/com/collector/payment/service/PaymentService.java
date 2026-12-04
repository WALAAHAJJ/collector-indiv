package com.collector.payment.service;

import com.collector.payment.card.CardDeclinedException;
import com.collector.payment.card.CardDetails;
import com.collector.payment.card.CardValidator;
import com.collector.payment.domain.Payment;
import com.collector.payment.domain.PaymentStatus;
import com.collector.payment.repository.PaymentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository repository;
    private final CardValidator cardValidator;
    private final Clock clock;

    public PaymentService(PaymentRepository repository, CardValidator cardValidator, Clock clock) {
        this.repository = repository;
        this.cardValidator = cardValidator;
        this.clock = clock;
    }

    /**
     * Débite la carte. Un paiement refusé est quand même enregistré (état « refusé », avec son motif),
     * puis l'exception est relancée : {@code noRollbackFor} empêche l'annulation de cette trace.
     *
     * @throws CardDeclinedException si la carte est invalide, expirée ou refusée
     */
    @Transactional(noRollbackFor = CardDeclinedException.class)
    public Payment charge(UUID userId, BigDecimal amount, CardDetails card, UUID idempotencyKey) {
        Payment previous = repository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (previous != null) {
            return replay(previous, userId, amount);
        }

        Instant now = Instant.now(clock);

        try {
            cardValidator.validate(card);
        } catch (CardDeclinedException exception) {
            repository.save(Payment.declined(userId, amount, card.last4(), exception.getMessage(), now)
                    .withIdempotencyKey(idempotencyKey));
            throw exception;
        }

        return repository.save(Payment.succeeded(userId, amount, card.last4(), now).withIdempotencyKey(idempotencyKey));
    }

    /**
     * La même demande rejouée (réponse perdue, nouvel essai) renvoie le résultat déjà obtenu, sans nouveau débit.
     * Une clé réutilisée pour un autre payeur ou un autre montant est une erreur : 409.
     */
    private Payment replay(Payment previous, UUID userId, BigDecimal amount) {
        if (!previous.getUserId().equals(userId) || previous.getAmount().compareTo(amount) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette clé d'idempotence a déjà servi pour une autre demande.");
        }
        if (previous.getStatus() == PaymentStatus.DECLINED) {
            throw new CardDeclinedException(previous.getDeclineReason());
        }
        return previous;
    }

    /** Paiements acceptés (et non remboursés) créés avant la date donnée : sert au rapprochement avec les commandes. */
    @Transactional(readOnly = true)
    public List<Payment> succeededBefore(Instant before) {
        return repository.findByStatusAndCreatedAtBeforeOrderByCreatedAt(PaymentStatus.SUCCEEDED, before);
    }

    @Transactional(readOnly = true)
    public Payment get(UUID paymentId) {
        return find(paymentId);
    }

    /** Rembourse un paiement accepté : 404 s'il n'existe pas, 409 s'il n'est pas remboursable. */
    @Transactional
    public Payment refund(UUID paymentId) {
        Payment payment = find(paymentId);

        try {
            payment.refund(Instant.now(clock));
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }

        return repository.save(payment);
    }

    private Payment find(UUID paymentId) {
        return repository.findById(paymentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paiement introuvable."));
    }
}
