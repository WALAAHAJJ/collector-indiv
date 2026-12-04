package com.collector.notification.service;

import com.collector.notification.domain.Notification;
import com.collector.notification.domain.NotificationType;
import com.collector.notification.repository.NotificationRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationService {

    /** Le site n'affiche que les plus récentes : inutile de renvoyer tout l'historique. */
    static final int MAX_LISTED = 50;

    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public Notification create(UUID userId, NotificationType type, String message, UUID listingId) {
        return repository.save(new Notification(userId, type, message, listingId, now()));
    }

    /**
     * Crée la notification d'une étape de commande, une seule fois par personne et par étape : RabbitMQ peut livrer
     * un message plus d'une fois, la seconde livraison ne crée rien. Sans identifiant de commande (anciens messages),
     * la notification est créée telle quelle.
     *
     * @return vrai si la notification a été créée, faux si elle existait déjà
     */
    @Transactional
    public boolean createOnce(UUID userId, NotificationType type, String message, UUID listingId, UUID orderId) {
        if (orderId != null && repository.existsByUserIdAndTypeAndOrderId(userId, type, orderId)) {
            return false;
        }

        repository.save(new Notification(userId, type, message, listingId, now(), orderId));
        return true;
    }

    /**
     * Prévient le vendeur (vente) et l'acheteur (paiement confirmé) dans la même transaction : les deux notifications
     * sont créées ensemble ou pas du tout, et une livraison répétée du message ne les duplique pas.
     * L'acheteur peut manquer (anciens messages) : seul le vendeur est alors prévenu.
     */
    @Transactional
    public void createSale(UUID orderId, UUID listingId, UUID sellerId, String sellerMessage, UUID buyerId, String buyerMessage) {
        createOnce(sellerId, NotificationType.ORDER_SOLD, sellerMessage, listingId, orderId);

        if (buyerId != null) {
            createOnce(buyerId, NotificationType.ORDER_PAID, buyerMessage, listingId, orderId);
        }
    }

    @Transactional(readOnly = true)
    public List<Notification> list(UUID userId) {
        return repository.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, MAX_LISTED));
    }

    @Transactional(readOnly = true)
    public long countUnread(UUID userId) {
        return repository.countByUserIdAndReadAtIsNull(userId);
    }

    /** Une notification qui n'appartient pas à l'utilisateur est traitée comme introuvable (404). */
    @Transactional
    public Notification markRead(UUID id, UUID userId) {
        Notification notification = repository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification introuvable"));
        notification.markRead(now());
        return notification;
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return repository.markAllRead(userId, now());
    }

    /** L'heure est tronquée à la microseconde, la précision de la base : ce qu'on renvoie est ce qui est stocké. */
    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
