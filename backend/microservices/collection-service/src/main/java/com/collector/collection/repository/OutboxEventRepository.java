package com.collector.collection.repository;

import com.collector.collection.domain.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /** Les cinquante plus anciens événements non envoyés : l'ordre d'écriture est conservé. */
    List<OutboxEvent> findTop50ByPublishedAtIsNullOrderByCreatedAtAsc();

    long countByPublishedAtIsNull();

    /** Nettoyage : supprime les événements envoyés avant la date donnée. */
    long deleteByPublishedAtBefore(Instant limit);
}
