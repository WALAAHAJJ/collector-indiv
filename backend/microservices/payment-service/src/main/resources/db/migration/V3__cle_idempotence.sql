-- Clé d'idempotence : une même demande de paiement rejouée (réponse perdue, nouvel essai) ne débite qu'une fois.
-- Les paiements antérieurs n'en ont pas (colonne vide, plusieurs valeurs vides autorisées).

ALTER TABLE payments ADD COLUMN idempotency_key uuid;

CREATE UNIQUE INDEX uq_payments_idempotency_key ON payments (idempotency_key);
