# Architecture

Ce document décrit les composants de Collector, leurs responsabilités et la manière dont ils communiquent. Il commence par une vue sans aucune technologie, puis donne la réalisation actuelle, les flux principaux et les décisions prises. Ce qui n'existe pas encore est marqué « à venir ».

## 1. Vue d'ensemble, sans technologie

```mermaid
flowchart LR
    visiteur(["Visiteur, acheteur, vendeur"])
    admin(["Administrateur"])
    site["Site web"]
    passerelle["Passerelle"]
    comptes["Service des comptes"]
    annonces["Service des annonces"]
    paiement["Service de paiement"]
    notif["Service de notifications"]
    messagerie{{"Messagerie entre services"}}
    bdc[("Base des comptes")]
    bda[("Base des annonces")]
    bdp[("Base des paiements")]
    bdn[("Base des notifications")]

    visiteur --> site
    admin --> site
    site -->|"connexion, inscription (redirection)"| comptes
    site -->|"toute l'API"| passerelle
    passerelle --> annonces
    passerelle --> notif
    annonces -->|"paiement, remboursement"| paiement
    annonces -. "annonce décidée, commande payée, expédiée, reçue, remboursée" .-> messagerie
    messagerie -.-> notif
    comptes --- bdc
    annonces --- bda
    paiement --- bdp
    notif --- bdn
    comptes -. "clés publiques : le jeton signé est vérifié par chaque service" .- annonces
```

Le site ne contient aucune donnée : il appelle les services par la passerelle. Chaque service possède sa base, et aucun service n'accède à la base de l'autre.

## 2. Responsabilités

| Composant | Responsabilités | Ce qu'il ne fait pas |
|---|---|---|
| Site web | Afficher le catalogue, les formulaires, la page « Mes annonces » et l'administration (annonces et catégories) ; lire les catégories depuis l'API, avec une liste de secours si elle ne répond pas ; réduire les grandes photos avant l'envoi ; garder le jeton en mémoire et le renouveler avant son expiration | Aucune règle métier : il ne décide ni de la modération ni des droits |
| Keycloak | Créer les comptes, vérifier les mots de passe, bloquer les essais répétés, émettre les jetons signés avec le rôle, créer le compte administrateur au premier démarrage | Ne connaît pas les annonces |
| Service des annonces | Stocker les annonces, leurs photos (une par annonce, en base) et les catégories, appliquer la modération automatique, vérifier le jeton et les droits, publier le catalogue, offrir le back-office (annonces et catégories) | Ne gère ni les mots de passe ni les comptes |
| Base des comptes | Persister comptes et mots de passe hachés | — |
| Base des annonces | Persister annonces, statuts et motifs de modération | — |

## 3. Réalisation actuelle

```mermaid
flowchart LR
    nav(["Navigateur"])
    subgraph dev["Poste de développement : docker compose"]
        vite["Frontend React, serveur Vite<br/>port 5173"]
        gw["Gateway Caddy<br/>port 8090"]
        kc["Keycloak 26<br/>port 8180"]
        cs["collection-service<br/>Spring Boot, Java 21<br/>port 8081"]
        kdb[("PostgreSQL 17<br/>port 5434")]
        cdb[("PostgreSQL 17<br/>port 5433")]
        ns["notification-service<br/>Spring Boot, Java 21<br/>port 8083"]
        ndb[("PostgreSQL 17<br/>port 5435")]
        mq["RabbitMQ<br/>port 5672"]
    end

    nav --> vite
    nav -->|"connexion (PKCE)"| kc
    vite -->|"/api"| gw
    gw -->|"/api/collectibles<br/>/api/categories<br/>/api/orders<br/>/api/admin"| cs
    gw -->|"/api/notifications"| ns
    kc --- kdb
    cs --- cdb
    cs -->|"événements"| mq
    mq -->|"file notification.listing-events"| ns
    ns --- ndb
    kc -.->|"clés publiques"| cs
    kc -.->|"clés publiques"| ns
```

L'API passe par une passerelle Caddy (`gateway/Caddyfile`, port 8090 en local) : elle envoie `/api/notifications` au service de notifications et les autres routes (annonces, catégories, commandes, avis, vendeurs, administration) au service des annonces, ajoute des en-têtes de sécurité et journalise chaque requête. Le serveur Vite la contacte par `/api`. Sous Kubernetes, il relaie encore directement vers les services. En ligne, le Caddy du kit de déploiement (`deploy/Caddyfile`) joue ce rôle avec HTTPS. Chaque service vérifie lui-même le jeton : la passerelle ne remplace pas ce contrôle.

## 4. Flux principaux

### Inscription et connexion

```mermaid
sequenceDiagram
    actor U as Utilisateur
    participant S as Site web
    participant C as Keycloak
    U->>S: Clique sur « Se connecter »
    S->>C: Redirige vers la page de connexion (code d'autorisation, PKCE)
    U->>C: Saisit son mot de passe sur la page de Keycloak
    C-->>S: Code, échangé contre un jeton signé (5 minutes, rôles)
    S->>S: Garde le jeton en mémoire (jamais dans le stockage du navigateur)
```

### Dépôt d'une annonce et modération automatique

```mermaid
sequenceDiagram
    actor V as Vendeur
    participant S as Site web
    participant A as Service des annonces
    V->>S: Remplit le formulaire de dépôt
    S->>A: POST /api/collectibles avec le jeton
    A->>A: Vérifie la signature et prend le propriétaire dans le jeton
    A->>A: Applique les règles de modération
    alt e-mail, téléphone ou terme interdit
        A-->>S: Annonce enregistrée en statut « refusée » avec son motif
    else prix supérieur à 5 000 euros
        A-->>S: Annonce « en attente » de validation manuelle
    else sinon
        A-->>S: Annonce « approuvée », visible dans le catalogue
    end
```

### Validation par l'administrateur

```mermaid
sequenceDiagram
    actor Ad as Administrateur
    participant S as Site web
    participant A as Service des annonces
    Ad->>S: Ouvre « Administration »
    S->>A: GET /api/admin/collectibles?status=PENDING_REVIEW
    A->>A: Exige le rôle ADMIN dans le jeton
    A-->>S: Annonces en attente
    Ad->>S: Approuve ou refuse avec un motif
    S->>A: POST /api/admin/collectibles/{id}/approve ou /reject
    A-->>S: Annonce mise à jour
```

### Événements d'annonces (RabbitMQ)

```mermaid
sequenceDiagram
    participant A as Service des annonces
    participant R as RabbitMQ (échange collector.events)
    participant N as Service de notifications
    A->>A: Modère, ou l'administrateur décide
    A->>R: Publie listing.approved, listing.rejected ou listing.pending_review
    A->>R: Après un achat validé, publie order.paid (vente)
    Note over A,R: Boîte d'envoi : l'événement est écrit en base avec la modification,<br/>puis envoyé par une tâche. Si RabbitMQ est arrêté, il attend et repart au retour
    R-->>N: Livre le message à sa file « notification.listing-events »
    N->>N: Crée une notification pour le propriétaire ou le vendeur, rédigée en français
```

Le message est un texte (le nom de l'annonce) ; le vendeur, l'identifiant de l'annonce, le nouveau statut et le motif voyagent dans les en-têtes AMQP. Une vente suit le même principe avec la clé `order.paid` : en-têtes `orderId`, `listingId`, `sellerId` et `sellerNet` (le gain net, en texte pour éviter toute perte de précision). Le suivi de commande ajoute `order.shipped` (destinataire : l'acheteur), `order.delivered` (destinataire : le vendeur) et `order.refunded` (remboursement par l'administration, destinataire : l'acheteur), avec les en-têtes `orderId`, `listingId`, `buyerId` et `sellerId` : le service des commandes ne décide pas qui est prévenu, c'est le service de notifications qui choisit l'en-tête à lire. La file `notification.listing-events` est liée à cinq clés (`listing.*`, `order.paid`, `order.shipped`, `order.delivered`, `order.refunded`) : elle garde son nom pour ne pas laisser une file orpheline dans RabbitMQ.

L'événement de vente n'est envoyé qu'après validation (« commit ») de la transaction d'achat. Sans cela, un échec d'enregistrement après l'envoi préviendrait le vendeur d'une vente qui n'a pas eu lieu.

### Achat d'une annonce (paiement par le service de paiement)

```mermaid
sequenceDiagram
    participant U as Acheteur
    participant A as Service des annonces
    participant P as Service de paiement
    participant B as Base des annonces
    U->>A: POST /api/orders (annonce, carte) avec le jeton
    A->>B: Lit l'annonce en la verrouillant
    A->>A: Contrôles : approuvée, pas déjà vendue, pas la sienne
    A->>A: Calcule commission, total, gain du vendeur
    A->>P: Prélever le total (jeton de l'acheteur transmis)
    alt carte refusée
        P-->>A: 402
        A-->>U: 402, rien n'est modifié
    else service de paiement arrêté
        A-->>U: 503, rien n'est débité
    else carte acceptée
        P-->>A: Paiement accepté (identifiant)
        A->>B: Annonce vendue + commande (4 derniers chiffres, identifiant du paiement)
        alt l'enregistrement échoue
            A->>P: Rembourser (compensation)
            A-->>U: Erreur
        else enregistrement validé
            A-->>U: 201, détail de la commande
        end
    end
```

Le verrou sur l'annonce fait attendre un second acheteur arrivé au même instant ; quand il obtient la main, l'annonce est vendue et il reçoit 409.

## 5. Décisions d'architecture

| Décision | Raison | Limite ou conséquence |
|---|---|---|
| Trois services séparés, une base chacun | Les annonces, les paiements et les notifications évoluent à des rythmes différents ; une panne ou une faille de l'un n'ouvre pas la base de l'autre | Pas de jointure entre les bases : les annonces ne connaissent un vendeur que par son identifiant |
| Jeton JWT signé par Keycloak avec une clé privée (RS256) ; les services ne connaissent que les clés publiques | Aucun secret à partager entre services ; un service compromis ne peut pas fabriquer de jetons | Chaque service télécharge les clés publiques de Keycloak ; si Keycloak est arrêté, personne ne peut se connecter (les jetons déjà émis restent valables 5 minutes) |
| Le propriétaire d'une annonce vient du jeton | Impossible d'écrire au nom d'un autre en modifiant le formulaire | — |
| Modération exécutée dans le service des annonces, au moment du dépôt | Simple et immédiate, sans composant supplémentaire | Ajouter la détection de fraude obligerait à modifier ce service ; la messagerie RabbitMQ permet de s'abonner sans le modifier (déjà fait pour les notifications) |
| Rôle `ADMIN` porté par le jeton (`realm_access.roles`) | Le service des annonces décide des droits sans rappeler Keycloak | Un changement de rôle ne prend effet qu'à l'expiration du jeton, soit 5 minutes au plus |
| Les événements passent par une boîte d'envoi en base (patron « outbox ») | L'événement est écrit dans la même transaction que l'achat ou la modération, puis une tâche l'envoie à RabbitMQ toutes les 2 secondes : une panne de RabbitMQ ne bloque jamais l'utilisateur **et** n'efface aucun événement | Garantie « au moins une fois » : un arrêt entre l'envoi et le marquage peut renvoyer un événement (les notifications de vente et de paiement sont dédupliquées) ; un délai de quelques secondes ; une table à surveiller et à nettoyer (purge chaque nuit après sept jours) |
| Paiement dans un service à part (`payment-service`), derrière l'interface `PaymentGateway` | Le paiement a sa propre base et ses propres règles ; un vrai prestataire (Stripe, par exemple) remplacerait l'intérieur du service sans toucher au reste | Cartes de test seulement ; pas de contestation ni de versement au vendeur ; le numéro de carte traverse le réseau interne sans TLS |
| Erreurs métier : exceptions dédiées (`NotFoundException`, `ConflictException`...) et un `@RestControllerAdvice` par service | Les services et les contrôleurs décrivent la règle non respectée sans connaître HTTP ; la correspondance avec les codes (404, 409, 402...) est écrite à un seul endroit par service et testée | Un petit paquet `error` est répété dans chaque service : ils restent indépendants, sans bibliothèque commune |
| Remboursement automatique plutôt que transaction répartie | Le débit se passe dans un autre service : la base ne peut pas l'annuler ; on rembourse si la transaction des commandes échoue | Une réponse de paiement perdue est rejouée une fois avec la même clé d'idempotence (pas de second débit). Si le service des commandes plante entre le débit et la commande, ou si le remboursement échoue aussi, une tâche planifiée (toutes les 10 minutes) compare les paiements acceptés de payment-service aux commandes et rembourse ceux qui n'ont pas de commande depuis plus de 15 minutes ; en production, une file de reprises (outbox) serait plus robuste |
| Notifications sans doublon | RabbitMQ garantit « au moins une fois » : un message peut être livré deux fois | Le service de notifications enregistre la commande à l'origine de chaque notification et un index unique (personne, type, commande) empêche le doublon ; la vente et la confirmation de paiement sont créées dans la même transaction. Les notifications d'annonces ne sont pas dédupliquées : refuser plusieurs fois la même annonce prévient plusieurs fois, c'est voulu |
| Achat dans le service des annonces, avec un verrou sur l'annonce | Marquer vendue et enregistrer la commande doivent réussir ou échouer ensemble ; une seule base, donc une seule transaction | Si les commandes devenaient un service séparé, il faudrait une transaction répartie (patron « saga ») |
| Passerelle Caddy devant les services | Une seule adresse pour le navigateur, des en-têtes de sécurité et des journaux au même endroit, pas de réglage de partage entre origines | Chaque service vérifie quand même le jeton ; Kubernetes appelle encore les services directement |

## 6. Évolutivité

Le sujet demande de pouvoir ajouter vite de nouvelles fonctionnalités (enchères, événements, bot d'avant-vente, analyse des ventes). L'architecture le permet ainsi :

- **Un nouveau besoin devient un nouveau service** : il a sa base, vérifie le même jeton et reçoit sa route dans la passerelle. Les services existants ne changent pas.
- **Les échanges entre services passent par une messagerie (RabbitMQ)**, déjà utilisée pour les notifications. Quand une annonce est décidée ou qu'une commande change d'état, le service des annonces publie un événement ; les notifications s'y abonnent sans que ce service les connaisse. La détection de fraude ou l'analyse des ventes s'abonneraient de la même façon.
- **Chaque service se déploie séparément** : une image Docker par service, construite par la CI.

Cible, avec les composants à venir en pointillés :

```mermaid
flowchart LR
    site["Site web"]
    comptes["Keycloak : comptes et connexion"]
    passerelle["Passerelle"]
    annonces["Service des annonces"]
    paiement["Service de paiement"]
    bus{{"Messagerie RabbitMQ"}}
    notif["Notifications"]
    fraude["Détection de fraude (à venir)"]
    chat["Chat (à venir)"]

    site --> comptes
    site --> passerelle
    passerelle --> annonces
    passerelle --> notif
    passerelle -.-> chat
    annonces --> paiement
    annonces -. "annonce décidée, commande payée, expédiée, reçue, remboursée" .-> bus
    bus --> notif
    bus -.-> fraude

    classDef planned stroke-dasharray: 5 5
    class fraude,chat planned
```
