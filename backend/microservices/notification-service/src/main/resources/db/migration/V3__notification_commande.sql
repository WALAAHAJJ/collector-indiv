-- Une étape de commande (vente, expédition, réception, remboursement) ne prévient chaque personne qu'une fois :
-- si RabbitMQ renvoie le message, la notification n'est pas créée en double.
-- Les notifications d'annonces et les anciennes lignes n'ont pas de commande (colonne vide, plusieurs valeurs vides autorisées).

ALTER TABLE notifications ADD COLUMN order_id uuid;

CREATE UNIQUE INDEX uq_notifications_order_step ON notifications (user_id, type, order_id);
