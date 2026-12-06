# API

Routes du collection-service (port 8081), du notification-service (port 8083) et du payment-service (interne : son port n'est pas publié). « jeton » désigne le jeton de connexion émis par Keycloak : l'utilisateur est toujours celui du jeton, jamais celui de la requête.

| Route | Accès | Rôle |
|---|---|---|
| `GET /api/categories` | public | Liste des catégories, avec leur illustration |
| `GET /api/collectibles/catalog?category=&search=` | public | Annonces approuvées |
| `POST /api/orders/{id}/review` | acheteur | Note (1 à 5) et commentaire (500 caractères) sur une commande reçue : 403 si ce n'est pas l'acheteur, 404 pour un tiers, 409 si la commande n'est pas reçue ou déjà notée |
| `GET /api/reviews/mine` | jeton | Avis écrits par l'utilisateur |
| `GET /api/sellers/{id}/reviews` | public | Moyenne (au dixième), nombre d'avis et 20 derniers avis d'un vendeur |
| `GET /api/collectibles/catalog/{id}` | public | Fiche d'une annonce approuvée ou vendue (404 si en attente, refusée ou inconnue) |
| `POST /api/collectibles` | jeton | Déposer une annonce |
| `GET /api/collectibles?ownerId=` | jeton | Mes annonces (uniquement les siennes) |
| `GET /api/collectibles/{id}` | jeton | Une annonce approuvée, ou la sienne |
| `PUT` / `DELETE /api/collectibles/{id}` | jeton | Modifier ou supprimer sa propre annonce |
| `POST` / `DELETE /api/collectibles/{id}/photo` | jeton | Ajouter, remplacer ou retirer la photo de sa propre annonce (JPEG, PNG ou WebP, 1 Mo au maximum) |
| `GET /api/collectibles/{id}/photo` | public si l'annonce est approuvée, sinon propriétaire ou administrateur | Lire la photo d'une annonce |
| `POST /api/orders` | jeton | Acheter une annonce approuvée avec une carte de test (402 si la carte est refusée, 409 si déjà vendue, 403 pour sa propre annonce, 503 si le service de paiement ne répond pas : rien n'est débité) |
| `GET /api/orders/purchases` | jeton | Mes achats |
| `GET /api/orders/sales` | jeton | Mes ventes, avec la commission et mon gain net |
| `POST /api/orders/{id}/ship` | jeton | Le vendeur marque la commande expédiée (403 si ce n'est pas le vendeur, 409 si pas dans l'état « payée ») |
| `GET /api/orders/{id}/receipt` | acheteur | Reçu d'achat en PDF (404 pour toute autre personne que l'acheteur) |
| `POST /api/orders/{id}/deliver` | jeton | L'acheteur confirme la réception (403 si ce n'est pas l'acheteur, 409 si pas encore expédiée) |
| `GET /api/admin/collectibles?status=` | administrateur | Annonces par statut (par défaut : en attente) |
| `POST /api/admin/collectibles/{id}/approve` | administrateur | Approuver une annonce |
| `POST /api/admin/collectibles/{id}/reject` | administrateur | Refuser une annonce, avec un motif obligatoire |
| `DELETE /api/admin/collectibles/{id}` | administrateur | Supprimer une annonce contraire à la charte |
| `GET /api/admin/orders` | administrateur | Toutes les commandes, les plus récentes d'abord |
| `POST /api/admin/orders/{id}/refund` | administrateur | Rembourser une commande par payment-service (409 si déjà remboursée ou sans paiement, 503 si le service de paiement ne répond pas) ; une commande non expédiée remet l'objet en vente |
| `POST /api/admin/categories` | administrateur | Créer une catégorie (nom unique, illustration) |
| `DELETE /api/admin/categories/{id}` | administrateur | Supprimer une catégorie, refusé si des annonces l'utilisent |

## Paiements (payment-service)

Appelées uniquement par le collection-service avec son jeton de service (client Keycloak `collection-service`, audience `payment-service`) ; un jeton d'utilisateur est refusé (401). Le collection-service a déjà authentifié l'acheteur et contrôlé ses droits : il indique le payeur (`payerId`) dans la demande, avec une clé d'idempotence (`idempotencyKey`) propre à la tentative d'achat : rejouer la même demande renvoie le paiement déjà fait (ou le même refus) sans débiter une seconde fois, et réutiliser la clé pour un autre montant ou un autre payeur répond 409.

| Route | Accès | Rôle |
|---|---|---|
| `POST /api/payments` | jeton de service | Prélever un montant (carte, titulaire, expiration, cryptogramme). 201 si accepté, 402 si refusé (la tentative est conservée), 400 si la requête est invalide (payeur ou clé d'idempotence absents compris) |
| `GET /api/payments?succeededBefore=<date ISO>` | jeton de service | Lister les paiements acceptés (non remboursés) créés avant la date : le collection-service les rapproche de ses commandes |
| `GET /api/payments/{id}` | jeton de service | Lire un paiement (404 s'il n'existe pas) ; seuls les 4 derniers chiffres de la carte existent |
| `POST /api/payments/{id}/refund` | jeton de service | Rembourser un paiement accepté, une seule fois (409 sinon, 404 s'il n'existe pas) |

Cartes de test : `4242 4242 4242 4242` est acceptée, `4000 0000 0000 0002` est toujours refusée, une date passée est refusée.

## Notifications (notification-service)

| Route | Accès | Rôle |
|---|---|---|
| `GET /api/notifications` | jeton | Mes notifications |
| `GET /api/notifications/unread-count` | jeton | Nombre de notifications non lues |
| `POST /api/notifications/{id}/read` | jeton | Marquer une notification comme lue (404 si elle n'est pas la mienne) |
| `POST /api/notifications/read-all` | jeton | Tout marquer comme lu |

## Format des erreurs

Quand une règle n'est pas respectée, chaque service répond avec le code HTTP adapté et un corps JSON identique :

```json
{ "status": 409, "error": "Conflict", "message": "Cette annonce est déjà vendue." }
```

Codes utilisés : 400 (demande incorrecte), 401 (jeton invalide), 402 (paiement refusé), 403 (droit insuffisant), 404 (introuvable), 409 (conflit avec l'état actuel), 413 (fichier trop gros) et 503 (service dont dépend l'opération indisponible). Le message est écrit pour l'utilisateur et ne contient aucun détail interne. Les erreurs de validation des champs et les refus de la sécurité (401, 403 sans jeton ou sans droit) gardent la réponse standard de Spring.

