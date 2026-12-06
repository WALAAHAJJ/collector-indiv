-- Boîte d'envoi (outbox) : les événements destinés à RabbitMQ sont écrits ici, dans la même transaction que la
-- modification qui les provoque, puis envoyés par une tâche. Un événement n'est donc plus perdu si RabbitMQ est arrêté.

CREATE TABLE outbox_events (
    id           uuid                        NOT NULL PRIMARY KEY,
    routing_key  varchar(60)                 NOT NULL,
    message_id   varchar(36)                 NOT NULL,
    occurred_at  timestamp(6) with time zone NOT NULL,
    body         varchar(500)                NOT NULL,
    headers      varchar(2000)               NOT NULL,
    created_at   timestamp(6) with time zone NOT NULL,
    published_at timestamp(6) with time zone,
    attempts     integer                     NOT NULL DEFAULT 0,
    last_error   varchar(500)
);

CREATE INDEX idx_outbox_events_pending ON outbox_events (published_at, created_at);
