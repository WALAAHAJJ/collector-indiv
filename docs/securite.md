# Politique de sécurité

Ce document décrit comment Collector protège son code, ses données et ses utilisateurs, et comment cette protection s'améliore au fil du projet. Il distingue ce qui est **en place** de ce qui reste **à faire** : rien n'est annoncé avant d'exister.

Collector manipule des comptes, des échanges entre particuliers et, à terme, des paiements : la sécurité est une exigence de premier plan du cahier des charges.

## 1. Inventaire du parc applicatif

| Composant | Technologie | Rôle | Données sensibles |
|---|---|---|---|
| Keycloak | image `quay.io/keycloak/keycloak:26.8.1`, port 8180 | Comptes, connexion, rôles, jetons | e-mails, mots de passe hachés |
| payment-service | Java 21, Spring Boot 4.1.2, réseau interne (port non publié) | Paiements et remboursements | montants, 4 derniers chiffres de carte |
| notification-service | Java 21, Spring Boot 4.1.2, port 8083 | Notifications des utilisateurs | notifications personnelles |
| collection-service | Java 21, Spring Boot 4.1.2, port 8081 | Annonces, modération, back-office | annonces, identifiants de vendeurs |
| frontend | React 19 compilé, servi par nginx (port 8080 dans l'image, 5173 en développement) | Site | aucune (jeton gardé en mémoire, jamais dans le stockage du navigateur) |
| base de Keycloak | PostgreSQL 17, port 5434 | Stockage des comptes de Keycloak | comptes, mots de passe hachés |
| base des annonces | PostgreSQL 17, port 5433 | Stockage du collection-service | annonces |
| intégration continue | GitHub Actions | Tests, analyses, build | secret `SONAR_TOKEN` |
| analyse de qualité | SonarCloud | Qualité et sécurité du code | aucune |
| scan de sécurité | Trivy | Dépendances, secrets, configuration | aucune |
| mises à jour | Dependabot | Dépendances Maven, npm, Docker, Actions | aucune |

Chaque nouveau composant (broker de messages, orchestrateur, base de supervision) sera ajouté à ce tableau avant sa mise en service.

## 2. Mesures en place

| Domaine | Mesure | Où |
|---|---|---|
| Mots de passe | Saisis sur la page de Keycloak, jamais vus par le site ni par les services ; hachés par Keycloak | Keycloak |
| Authentification | SSO par Keycloak (choix justifié dans `docs/comparaisons.md`) : code d'autorisation avec PKCE (S256), pas de flux par mot de passe côté site ; jeton JWT signé RS256, valable 5 minutes, renouvelé par le site ; protection contre les essais répétés (blocage après 5 échecs) ; mot de passe d'au moins 8 caractères, différent du nom et de l'e-mail, 3 derniers refusés ; renouvellement à usage unique (rotation) ; journal des connexions activé | Keycloak, site |
| Vérification des jetons | Signature (clés publiques de Keycloak), émetteur, expiration ; aucun secret partagé entre les utilisateurs et les services ; collection-service et notification-service exigent l'audience `collector-api` (ajoutée par Keycloak aux jetons du site) ; payment-service vérifie en plus l'audience (`payment-service`) et l'appelant autorisé (`azp` = `collection-service`) | collection-service, notification-service, payment-service |
| Autorisation | Seuls le catalogue, la fiche d'une annonce approuvée ou vendue et la réputation d'un vendeur (moyenne et avis) sont publics (une annonce en attente ou refusée répond 404, comme une annonce inconnue) ; le propriétaire d'une annonce vient du jeton, jamais du formulaire ; un avis n'est possible que pour l'acheteur d'une commande reçue, une seule fois (contrainte d'unicité en base) ; routes `/api/admin` réservées au rôle `ADMIN` | collection-service |
| Compte administrateur | Créé dans Keycloak au premier démarrage depuis des variables d'environnement, sans mot de passe par défaut ; l'inscription publique ne donne jamais le rôle `ADMIN` | Keycloak |
| Erreurs | Codes HTTP exacts (400, 401, 402, 403, 404, 409, 413, 503), sans détail interne : les services lèvent des exceptions métier, traduites en réponses à un seul endroit (`ApiExceptionHandler`) | les trois services |
| Données saisies | Validation côté serveur (prix, longueurs, formats) ; requêtes SQL paramétrées | DTO, repository |
| Contournement de la plateforme | Modération automatique : e-mail, téléphone et termes interdits refusés, prix très élevé en validation manuelle | collection-service |
| Paiement | Numéro de carte jamais enregistré ni journalisé (seuls les 4 derniers chiffres sont gardés, `toString` masque le reste) ; acheteur pris dans le jeton de connexion par collection-service, qui seul peut appeler payment-service (jeton de service, port non publié, NetworkPolicy sous Kubernetes) ; achat de sa propre annonce refusé ; annonce verrouillée pendant l'achat contre le double achat ; montants en `BigDecimal` | collection-service |
| Photos | Format reconnu par le contenu du fichier (JPEG, PNG, WebP) et non par son nom ; 1 Mo au maximum (413 sinon) ; photo d'une annonce non approuvée visible seulement de son propriétaire et des administrateurs ; photo supprimée avec l'annonce | collection-service |
| Interface | Identifiants validés (UUID) avant de construire une adresse d'API (y compris celle des notifications) ; la cloche n'affiche que les notifications du propriétaire du jeton, filtrées par le service ; aucun `innerHTML` ; fenêtres natives `<dialog>` ; coordonnées de carte gardées seulement dans le formulaire (jamais dans le stockage du navigateur), numéro et code effacés dès la réponse du serveur, champs déclarés `cc-number` / `cc-csc` pour le remplissage automatique du navigateur | frontend |
| Limitation de débit | 600 requêtes par minute et par client (adresse transmise par le proxy, sinon adresse de connexion) ; au-delà, réponse 429 avec `Retry-After` ; contrôles de santé exclus ; réglable par `RATE_LIMIT_PER_MINUTE` | collection-service |
| Secrets | `.env` hors du dépôt, `.env.example` sans valeur réelle, `SONAR_TOKEN` en secret GitHub | dépôt |
| Conteneurs | Les quatre images s’exécutent avec un utilisateur sans privilèges | Dockerfiles |

## 3. Détection automatique

| Outil | Ce qu'il cherche | Quand | Effet |
|---|---|---|---|
| Trivy | Failles des dépendances (avec correctif disponible), secrets oubliés, erreurs de configuration (Docker), de gravité haute ou critique | à chaque push | **fait échouer la CI** |
| Trivy (images) | Mêmes failles dans les images finales (système de base, bibliothèques embarquées), en CI puis sur l'image publiée (amd64 et arm64) | CI, puis CD avant signature | **fait échouer la CI, ou le CD : l'image n'est pas signée** |
| Cosign et manifeste | Chaque image publiée est signée ; le manifeste des quatre digests n'existe que si les quatre sont publiées, scannées et signées ; déploiement par digest | CD | pas de manifeste, pas de déploiement |
| SonarCloud | Bugs, vulnérabilités, doublons, couverture | à chaque push sur `main` | Quality Gate : conditions sur le code nouveau (couverture, doublons, notes) |
| Dependabot | Dépendances obsolètes ou vulnérables | chaque semaine | pull requests triées à la main |
| Tests automatiques | Régressions, contrôle d'accès (401, 403) | à chaque push | font échouer la CI |

## 4. Amélioration continue : des exemples réels

Le cycle est toujours le même : **détecter, analyser, corriger, vérifier, documenter**. Voici ce qu'il a produit dans ce projet.

| Détecté par | Constat | Correction |
|---|---|---|
| Trivy | Règle DS-0002 : les trois Dockerfiles s'exécutaient en root | Création d'un utilisateur dédié (`USER app`, `USER node`), puis Trivy rendu bloquant |
| SonarCloud | Alertes « Client-Side Request Forgery » : identifiants utilisateur collés dans des adresses d'API | Module `api.ts` : identifiants validés par expression régulière d'UUID et encodés |
| SonarCloud | Règle `tssecurity:S8476` (Client-Side Request Forgery) sur l'appel du catalogue, `App.tsx` et `ListingPage.tsx` : la note de sécurité du Quality Gate passe à B | Analysées une à une puis classées **faux positifs**, avec justification : le chemin appelé est fixe (`/api/collectibles/catalog`), le seul paramètre variable passe par `URLSearchParams` (encodé) et la recherche est limitée à 100 caractères ; l'utilisateur ne choisit ni l'hôte ni le chemin. Décision tracée dans SonarCloud |
| SonarCloud | Expression régulière à coût super-linéaire dans la modération (risque de blocage sur un texte hostile) | E-mail borné, téléphone détecté par un parcours linéaire, test sur une entrée d'un million de caractères |
| SonarCloud | Fenêtres cliquables sans équivalent clavier (accessibilité) | Composant `Modal` : balise `<dialog>`, bouton de fermeture, touche Échap |
| Essai manuel | Les erreurs d'authentification (409, 400) arrivaient en 401 vide, route `/error` interdite | Route autorisée, tests ajoutés |
| Dependabot | Mises à jour vers Java 24 et 25 (hors support long) et vers une version majeure de TypeScript | Refusées et exclues dans `dependabot.yml` ; seules les mises à jour sûres ont été fusionnées |
| Dependabot | Analyse Sonar en échec sur les pull requests, faute d'accès au secret | Étape Sonar ignorée pour Dependabot, qui n'a pas accès aux secrets |

## 5. Analyse des risques

Gravité = impact si le risque se réalise. Probabilité estimée pour un site de cette taille.

| Risque | Gravité | Probabilité | Mesure en place | Reste à faire |
|---|---|---|---|---|
| Vol de compte par mot de passe faible ou deviné | haute | moyenne | Keycloak : hachage, blocage après 5 échecs | règles de mot de passe, double authentification |
| Jeton volé ou falsifié | haute | faible | signature RS256 (clé privée seulement chez Keycloak), durée de 5 minutes, jeton en mémoire | HTTPS en production |
| Lecture ou modification des annonces d'un autre | haute | faible | contrôle du propriétaire côté serveur, tests 401 et 403 | — |
| Élévation de privilèges (devenir administrateur) | haute | faible | rôle porté par le jeton signé, aucune route publique pour le changer | journal des actions d'administration |
| Échange de coordonnées hors plateforme | moyenne | haute | modération automatique | analyse des messages du futur chat |
| Dépendance vulnérable | haute | moyenne | Dependabot, Trivy bloquant | — |
| Secret publié dans le dépôt | haute | faible | `.env` ignoré, analyse de secrets par Trivy | rotation régulière des secrets |
| Conteneur compromis | haute | faible | utilisateur sans privilèges | analyse des images construites |
| Notification de vente trompeuse | faible | faible | événement envoyé seulement après validation de l'achat, message incomplet ou au montant invalide abandonné, aucune donnée de carte dans l'événement | — |
| Fuite de données de carte | haute | faible | numéro complet jamais stocké ni journalisé (4 derniers chiffres seulement, `toString` masqué), effacé de l'écran après paiement, carte de test uniquement | le numéro de carte transite en clair entre collection-service et payment-service, à l'intérieur du réseau Docker ; avec un vrai prestataire : formulaire hébergé par lui, pour que la carte ne passe jamais par nos serveurs, le compte de service (client credentials) est déjà en place |
| Double achat ou achat de sa propre annonce | moyenne | moyenne | verrou sur l'annonce, contrôle du vendeur, tests 403 et 409 | — |
| Fraude (prix aberrant, vendeur suspect) | moyenne | moyenne | prix > 5 000 € en validation manuelle | composant antifraude dédié alimenté par les changements de prix |
| Déni de service | moyenne | moyenne | — | limitation de débit |
| Interception du trafic | haute | faible en local | — | HTTPS dès la mise en ligne |

## 6. Gestion des incidents (procédure cible)

Cette procédure est décrite mais n'a pas encore été exercée.

1. **Détecter** : alerte de la CI, de SonarCloud, de Dependabot, ou signalement d'un utilisateur.
2. **Contenir** : couper l'accès concerné (suspendre le compte, retirer l'annonce par le back-office, arrêter le service).
3. **Analyser** : lire les journaux Docker, retrouver le commit ou la configuration en cause.
4. **Corriger** : correctif sur une branche, tests, revue, fusion.
5. **Rétablir** : redéployer, vérifier.
6. **Documenter et améliorer** : ajouter une ligne au tableau de la partie 4 et un test qui empêche le retour.

Cas particulier : **fuite d'un secret**. Changer immédiatement la valeur (`SONAR_TOKEN` se régénère dans SonarCloud), puis vérifier qu'elle n'apparaît plus dans l'historique du dépôt.

## 7. Supervision

| Élément | État |
|---|---|
| Santé des services (`/actuator/health`) | en place |
| Journaux des conteneurs (`docker compose logs`) | en place |
| Résultats de la CI à chaque push | en place |
| Métriques et tableaux de bord (Prometheus, Grafana) | à faire |
| Alertes automatiques | à faire |

## 8. Prochaines étapes de sécurité

1. Supervision : métriques et tableau de bord.
2. Analyse des images Docker construites, en plus du dépôt.
3. Limitation de débit sur les deux autres services et sur la page de connexion (Keycloak).
4. Journal des actions d'administration.
5. HTTPS et en-têtes de sécurité dès qu'un déploiement existe.
