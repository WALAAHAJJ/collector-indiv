# Collector

**La place de marché des objets de collection du quotidien.**

Collector met en relation des particuliers qui veulent vendre ou trouver des timbres, des pièces, des cartes postales, des cassettes, des vinyles ou des figurines. Pas de luxe ni de brocante : ces objets qui rappellent des souvenirs, vendus en toute confiance.

| Pour les acheteurs | Pour les vendeurs | Pour l'équipe Collector |
|---|---|---|
| Un catalogue à parcourir par catégorie, avec recherche, tri, filtres de prix et d'état, favoris, et un onglet « Nouveautés » pour les dernières annonces | Un dépôt d'annonce en quelques clics, avec photo, et un suivi de chaque vente | Une modération automatique des annonces et un espace d'administration |
| Un paiement par carte (carte de test : aucun argent ne bouge), traité par son propre service et le suivi de la commande, de l'achat à la réception, avec un reçu PDF à télécharger | Une commission claire de 5 %, avec le gain net affiché pour chaque vente | Les catégories, les annonces et les remboursements gérés depuis le site |
| Les avis des autres acheteurs et une page publique pour chaque vendeur, avec ses annonces | Des notifications à chaque vente, expédition et réception | Une plateforme sécurisée et testée en continu |

Le site est disponible en **français et en anglais** (choix mémorisé). La session reste ouverte cinq minutes après un rechargement de la page, et un compte laissé sans activité pendant 15 minutes est déconnecté après avertissement.

Le détail de chaque fonctionnalité est dans [docs/fonctionnalites.md](docs/fonctionnalites.md) et la liste des routes dans [docs/api.md](docs/api.md).

## Architecture

```
 Navigateur ──▶ Frontend React (5173) ── connexion ──▶ Keycloak (8180)
                     │ /api                                 │ jeton signé
                     ▼                                      ▼
                Gateway (8090)
                     │
                     ▼
              collection-service (8081) ──▶ RabbitMQ ──▶ notification-service (8083)
                │         │                                 │
                │         └── HTTP ──▶ payment-service (réseau interne)
                │                            │
           PostgreSQL (5433)       PostgreSQL (5436)    PostgreSQL (5435)
```

- **frontend** : React, TypeScript, Vite.
- **gateway** : point d'entrée unique de l'API (Caddy, `gateway/Caddyfile`) : le site n'appelle que `http://localhost:8090`, qui envoie chaque requête au bon service. Chaque service vérifie lui-même le jeton.
- **collection-service** : annonces, modération, commandes. Spring Boot 4.1, Java 21. Ses événements partent par une boîte d'envoi en base (patron « outbox ») : écrits dans la même transaction que la vente, ils sont envoyés à RabbitMQ ensuite, et rien n'est perdu si RabbitMQ est arrêté un moment.
- **notification-service** : notifications de chaque utilisateur, alimentées par les événements RabbitMQ.
- **payment-service** : paiement par carte (contrôles, trace de chaque tentative, remboursement), joignable uniquement par collection-service (port non publié, jeton de service dédié).
- **Keycloak** : comptes, connexion, rôles, jetons. Chaque service vérifie la signature du jeton.

Chaque service a sa propre base de données, dont le schéma est versionné avec Flyway. Détails et schémas : [docs/architecture.md](docs/architecture.md).

## Lancer le projet

Prérequis : Docker et Node.js (Java 21 seulement pour lancer les tests hors Docker).

```bash
cp .env.example .env            # puis adapter les valeurs
docker compose up -d --build    # bases, RabbitMQ, Keycloak et les trois services
cd frontend
npm ci
npm run dev                     # http://localhost:5173
```

Le serveur Vite (`npm run dev`) est réservé au développement : il sert le code source. L'image de production (`frontend/Dockerfile`) compile le site et le sert avec nginx, sans code source ; `frontend/Dockerfile.dev` est l'image de développement.

- **Catalogue de démonstration** : mettre `DEMO_DATA=true` dans `.env`, puis `docker compose up -d --build collection-service`. 42 annonces sont créées une seule fois.
- **Compte administrateur** : créé au premier démarrage à partir de `ADMIN_USERNAME`, `ADMIN_EMAIL` et `ADMIN_PASSWORD` du fichier `.env`.
- **Paiement** : `PAYMENT_CLIENT_SECRET` (`openssl rand -hex 32`) est le secret du compte de service de collection-service, seul autorisé à appeler payment-service (son port n'est pas publié). Le realm n'étant importé qu'au premier démarrage de Keycloak, une installation existante doit être réinitialisée (`docker compose down -v`) ou recevoir le client `collection-service` par la console Keycloak.
- **Carte de test** : `4242 4242 4242 4242` est acceptée, `4000 0000 0000 0002` est refusée.
- **Interfaces** : Keycloak sur `http://localhost:8180`, RabbitMQ sur `http://localhost:15672`.

### Mettre en ligne

Une installation prête pour un serveur (HTTPS automatique, une seule adresse publique) est dans [`deploy/`](deploy) ;
le guide pas à pas est dans [docs/deploiement.md](docs/deploiement.md).

### Sur Kubernetes

Les mêmes services sont décrits pour Kubernetes dans [`k8s/`](k8s/README.md) (déploiements, bases et RabbitMQ avec volumes,
sondes de santé, mise à l'échelle) ; la CI valide ces fichiers à chaque push. Le déploiement continu (Kyverno : images
signées uniquement ; Argo CD : le cluster suit le dépôt ; tests de fumée) est décrit dans ce même guide. Ne pas lancer Docker Compose et le
cluster en même temps : ils se partagent les mêmes ports locaux.

## Tests et qualité

```bash
cd backend/microservices/collection-service && ./mvnw -B verify
cd backend/microservices/notification-service && ./mvnw -B verify
cd backend/microservices/payment-service && ./mvnw -B verify
cd frontend && npm run test:coverage && npm run lint && npm run build
```

À chaque push, la CI (`.github/workflows/ci.yml`) enchaîne le lint, les tests avec couverture, l'analyse SonarCloud des trois services et du site (le Quality Gate bloque la fusion), un scan Trivy, la validation des manifestes Kubernetes, un **test d'intégration** qui monte toute la pile avec Docker Compose et déroule un parcours réel (connexion, modération, achat par carte, double achat refusé, notifications, RabbitMQ arrêté puis relancé), puis la construction des quatre images Docker, scannées elles aussi par Trivy ; chaque étape ne démarre que si la précédente est verte. Pour un commit de `main` dont la CI est verte (vérifié aussi en lancement manuel), le CD (`.github/workflows/cd.yml`) publie les quatre images sur GitHub Container Registry (`ghcr.io/walaahajj/collector-indiv/<service>`, étiquette unique : le SHA du commit), les scanne telles que publiées, les signe, puis produit un manifeste des quatre digests : le déploiement se fait par digest (voir [k8s/README.md](k8s/README.md)). Sur Kubernetes, Kyverno refuse toute image qui n'est pas signée par ce workflow et Argo CD aligne le cluster sur le dépôt, avec des tests de fumée après chaque déploiement. Dependabot propose chaque semaine les mises à jour ; ses pull requests passent les mêmes contrôles que les autres. Stratégie complète : [docs/tests.md](docs/tests.md).

## Sécurité

- Authentification déléguée à Keycloak (SSO avec PKCE, jetons de 5 minutes, blocage après 5 échecs).
- API sans état : seuls le catalogue et les fiches d'annonces approuvées ou vendues sont publics.
- Propriétaire contrôlé côté serveur sur toute écriture ; identifiants validés avant de construire une adresse d'API.
- Déconnexion automatique après 15 minutes d'inactivité ; jetons gardés seulement cinq minutes si la page est rechargée.
- Limitation de débit : 600 requêtes par minute et par client sur l'API des annonces (réponse 429), réglable avec `RATE_LIMIT_PER_MINUTE`.
- Secrets hors du dépôt (`.env` non versionné, Gitleaks sur tout l'historique), conteneurs sans privilèges, images signées (Cosign) dont la signature est vérifiée par le cluster.

Démarche complète (risques, détection, incidents) : [docs/securite.md](docs/securite.md).

## Structure du dépôt

```
frontend/                                  site React
backend/microservices/collection-service  annonces, modération, commandes
backend/microservices/notification-service notifications
backend/microservices/payment-service      paiements et remboursements
keycloak/                                  configuration du realm (SSO)
gateway/                                   passerelle Caddy de l'API
k8s/  gitops/                              manifestes Kubernetes, politique Kyverno, Argo CD, tests de fumée
deploy/                                    installation pour un serveur (HTTPS automatique)
scripts/                                   test d'intégration, mise à jour des digests
demos/messaging/                           comparaison RabbitMQ et Kafka
docs/                                      documentation détaillée
compose.yaml                               bases de données et services
.github/                                   CI, CD et Dependabot
```

## Documentation

- [Fonctionnalités](docs/fonctionnalites.md) : état d'avancement, modération, paiement, catalogue et suivi de commande.
- [API](docs/api.md) : toutes les routes, avec leurs droits d'accès.
- [Architecture](docs/architecture.md) : composants, flux, décisions et évolutions prévues.
- [Référentiel des outils](docs/outils.md) : outils utilisés, rôle et emplacement.
- [Stratégie de tests](docs/tests.md) : types de tests, place dans la CI/CD.
- [Mise en ligne](docs/deploiement.md) : acheter un serveur et un domaine, installation et exploitation.
- [Supervision](docs/supervision.md) : observation optionnelle des services avec Coroot.
- [Comparaison des technologies](docs/comparaisons.md) : RabbitMQ contre Kafka.
- [Politique de sécurité](docs/securite.md) et [signalement d'une vulnérabilité](SECURITY.md).
