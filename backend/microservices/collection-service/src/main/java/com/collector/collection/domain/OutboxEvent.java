package com.collector.collection.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Un événement en attente d'envoi à RabbitMQ (patron « outbox »). Il est écrit dans la transaction qui le provoque ;
 * {@code publishedAt} reste vide tant que RabbitMQ ne l'a pas reçu.
 */
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    private static final int MAX_ERROR = 500;

    @Id
    private UUID id;

    @Column(nullable = false, length = 60)
    private String routingKey;

    @Column(nullable = false, length = 36)
    private String messageId;

    @Column(nullable = false)
    private Instant occurredAt;

    @Column(nullable = false, length = 500)
    private String body;

    @Column(nullable = false, length = 2000)
    private String headers;

    // Microsecondes : PostgreSQL ne garde pas les nanosecondes.
    @Column(nullable = false)
    private Instant createdAt;

    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    @Column(length = MAX_ERROR)
    private String lastError;

    protected OutboxEvent() {
    }

    public OutboxEvent(
            String routingKey,
            String messageId,
            Instant occurredAt,
            String body,
            String headers,
            Instant now
    ) {
        this.id = UUID.randomUUID();
        this.routingKey = routingKey;
        this.messageId = messageId;
        this.occurredAt = occurredAt.truncatedTo(ChronoUnit.MICROS);
        this.body = body;
        this.headers = headers;
        this.createdAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    public void markPublished(Instant now) {
        this.publishedAt = now.truncatedTo(ChronoUnit.MICROS);
        this.lastError = null;
    }

    public void markFailed(String error) {
        this.attempts++;
        String text = error == null ? "erreur inconnue" : error;
        this.lastError = text.length() > MAX_ERROR ? text.substring(0, MAX_ERROR) : text;
    }

    public UUID getId() {
        return id;
    }

    public String getRoutingKey() {
        return routingKey;
    }

    public String getMessageId() {
        return messageId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getBody() {
        return body;
    }

    public String getHeaders() {
        return headers;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }
}
