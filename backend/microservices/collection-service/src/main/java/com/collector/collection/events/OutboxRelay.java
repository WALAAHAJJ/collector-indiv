package com.collector.collection.events;

import com.collector.collection.domain.OutboxEvent;
import com.collector.collection.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Envoie à RabbitMQ les événements de la boîte d'envoi, dans l'ordre où ils ont été écrits.
 *
 * <ul>
 *   <li>RabbitMQ arrêté : l'événement reste dans la base, on réessaie au prochain passage (toutes les 2 secondes).</li>
 *   <li>Envoi réussi mais marquage raté (arrêt brutal) : l'événement repart une seconde fois. La garantie est
 *       « au moins une fois » ; le service de notifications ignore les doublons (même commande, même type).</li>
 *   <li>Alerte : si l'événement le plus ancien attend depuis plus de 5 minutes, une erreur est journalisée
 *       (au plus une fois par minute) avec le nombre d'événements bloqués.</li>
 * </ul>
 */
@Component
public class OutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration ALERT_EVERY = Duration.ofMinutes(1);

    private final OutboxEventRepository repository;
    private final RabbitTemplate rabbitTemplate;
    private final Clock clock;
    private final Duration alertAfter;
    private final Duration retention;
    private Instant lastAlert = Instant.EPOCH;

    public OutboxRelay(
            OutboxEventRepository repository,
            RabbitTemplate rabbitTemplate,
            Clock clock,
            @Value("${app.outbox.alert-after:PT5M}") Duration alertAfter,
            @Value("${app.outbox.retention:P7D}") Duration retention
    ) {
        this.repository = repository;
        this.rabbitTemplate = rabbitTemplate;
        this.clock = clock;
        this.alertAfter = alertAfter;
        this.retention = retention;
    }

    @Scheduled(fixedDelayString = "${app.outbox.interval:PT2S}", initialDelayString = "${app.outbox.initial-delay:PT10S}")
    public void relay() {
        relayPending();
    }

    /** Envoie jusqu'à cinquante événements en attente. Retourne le nombre d'événements envoyés. */
    public int relayPending() {
        List<OutboxEvent> pending = repository.findTop50ByPublishedAtIsNullOrderByCreatedAtAsc();
        int sent = 0;

        for (OutboxEvent event : pending) {
            try {
                rabbitTemplate.send(RabbitListingEventPublisher.EXCHANGE, event.getRoutingKey(), OutboxMessages.toMessage(event));
            } catch (AmqpException exception) {
                // RabbitMQ est injoignable : on garde l'ordre, on s'arrête et on réessaiera au prochain passage.
                event.markFailed(exception.getMessage());
                repository.save(event);
                alertIfStale(event);
                break;
            } catch (RuntimeException exception) {
                // Un événement illisible ne doit pas bloquer les suivants.
                LOGGER.error("Événement {} impossible à envoyer : {}", event.getId(), exception.toString());
                event.markFailed(exception.toString());
                repository.save(event);
                continue;
            }

            event.markPublished(clock.instant());
            repository.save(event);
            sent++;
        }

        return sent;
    }

    /** Supprime chaque nuit les événements envoyés depuis plus de sept jours. */
    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purge() {
        long deleted = repository.deleteByPublishedAtBefore(clock.instant().minus(retention));
        if (deleted > 0) {
            LOGGER.info("Boîte d'envoi : {} événement(s) ancien(s) supprimé(s).", deleted);
        }
    }

    private void alertIfStale(OutboxEvent oldest) {
        Instant now = clock.instant();
        Duration waiting = Duration.between(oldest.getCreatedAt(), now);

        if (waiting.compareTo(alertAfter) > 0 && Duration.between(lastAlert, now).compareTo(ALERT_EVERY) > 0) {
            lastAlert = now;
            LOGGER.error("ALERTE boîte d'envoi : {} événement(s) en attente, le plus ancien depuis {} minute(s). "
                            + "RabbitMQ est-il joignable ? Dernière erreur : {}",
                    repository.countByPublishedAtIsNull(), waiting.toMinutes(), oldest.getLastError());
        }
    }
}
