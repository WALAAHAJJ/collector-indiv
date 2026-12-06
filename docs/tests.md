# Stratégie de tests

Ce document décrit les types de tests de Collector, leur rôle, leur place dans la chaîne d'intégration continue et ce qui n'est pas encore testé.

## 1. Les tests en place

| Type | Objectif | Outils | Où | Nombre |
|---|---|---|---|---|
| Unitaires | Vérifier une règle isolée : modération, validation d'identifiants, catégories, session | JUnit 5, Vitest | `ModerationRulesTests`, `ModerationServiceTests`, `api.test.ts`, `auth.test.ts`, `categories.test.ts`, `useCategories.test.tsx`, `PhotoFormatTests`, `RabbitListingEventPublisherTests`, `ListingEventsTests`, `photoFile.test.ts` | inclus ci-dessous |
| Composants (frontend) | Vérifier chaque écran comme le ferait un utilisateur : saisie, clics, messages d'erreur | Vitest, Testing Library, jsdom | `frontend/tests` (dont `PurchaseDialog.test.tsx`, `MyOrders.test.tsx`, `ordersApi.test.ts`, `catalogue.test.ts`, `CatalogueControls.test.tsx`, `Pagination.test.tsx`, `favorites.test.tsx`, `reviewsApi.test.ts`, `ReviewForm.test.tsx`, `InfoPage.test.tsx`) | 413 au total côté frontend |
| Bout en bout (E2E) | Vérifier le site réel dans un navigateur : 12 annonces par page puis page suivante, recherche envoyée à l'API, aucun débordement horizontal sur téléphone ; l'API et Keycloak sont simulés | Playwright (Chromium) | `frontend/e2e/catalogue.e2e.mjs` | à chaque push (job Frontend) |
| Intégration de l'API | Faire traverser à une vraie requête toute la pile : contrôleur, validation, sécurité, base | Spring Boot Test, MockMvc, base H2 en mémoire | `src/test/java` des trois services | plus de 340 au total côté Java (collection-service, notification-service et payment-service) |
| Sécurité applicative | Vérifier les accès : 401 sans jeton, 403 pour un utilisateur ordinaire sur les routes d'administration, propriétaire d'une annonce, compte administrateur | MockMvc avec de vrais jetons signés (RS256, de la forme de ceux de Keycloak) | `AdminAccessTests`, `OwnershipSecurityTests`, `AdminBootstrapTests`, `PhotoTests`, `OrderApiTests`, `SoldListingGuardTests`, `SaleEventTests`, `RabbitSaleEventPublisherTests`, `OrderTrackingTests` | inclus ci-dessus |
| Analyse statique | Repérer les erreurs et mauvaises pratiques sans exécuter le code | ESLint, SonarCloud | CI | à chaque push |
| Dépendances et configuration | Repérer les failles connues, les secrets oubliés et les erreurs Docker | Trivy | CI | à chaque push |
| Images finales | Repérer les failles du système de base et des bibliothèques embarquées, telles qu'elles sont livrées | Trivy (image) | CI et CD | à chaque push, puis avant signature |
| Couverture | Mesurer la part du code exécutée par les tests | JaCoCo (Java), v8 (frontend) | rapports de CI | à chaque push |
| Construction | Vérifier que chaque service s'empaquette et que l'image Docker se construit | Maven, Docker | CI | à chaque push |

Le paiement est couvert à trois niveaux, plus les tests du payment-service lui-même (`CardValidatorTests` : clé de Luhn, carte expirée avec une horloge figée, carte toujours refusée ; `PaymentTests`, `PaymentApiTests` : 401, 201, 402, 400, payeur obligatoire, remboursement unique ; `PaymentApiTests` couvre aussi la clé d'idempotence (rejeu sans second débit, refus rejoué, clé réutilisée pour un autre montant : 409) et la liste des paiements acceptés ; `ServiceCallerValidatorTests` : jeton d'utilisateur, mauvaise audience ou mauvais appelant refusés) : `CommissionCalculatorTests` (arrondis au centime, taux hors limites, la somme vendeur + commission − port redonne toujours le prix), `RemotePaymentGatewayTests` (client HTTP face à un faux serveur : accepté, refusé, erreur serveur, service arrêté, remboursement, jeton de service envoyé) `PaymentReconciliationTests` (un paiement sans commande est remboursé une seule fois, une panne du service de paiement n'interrompt pas la tâche), le nouvel essai avec la même clé dans `RemotePaymentGatewayTests`, et `KeycloakServiceTokenProviderTests` (jeton obtenu, gardé jusqu'à son expiration, refus de Keycloak) et `PaymentCompensationTests` (remboursement automatique si l'achat échoue après le débit, 503 sans effet si le paiement est indisponible) et `OrderApiTests` (achat, 402, 403, 404, 409, 400, listes d'achats et de ventes, numéro de carte absent de la réponse). L'audience des jetons d'utilisateur est contrôlée par `AudienceValidatorTests` (collection-service et notification-service : jeton sans l'audience `collector-api` refusé).

Le suivi de commande est testé par `PurchaseOrderTests` (les transitions PAID → SHIPPED → DELIVERED et leurs interdits, sans base) et `OrderTrackingTests` (les rôles : vendeur expédie, acheteur confirme ; 403, 404 pour un tiers, 409 hors ordre, 401). `RabbitOrderStatusEventPublisherTests` vérifie les clés `order.shipped` / `order.delivered` / `order.refunded` et les en-têtes ; côté notifications, `ListingEventListenerTests` et `RabbitConfigTests` couvrent le bon destinataire (acheteur à l'expédition et au remboursement, vendeur à la réception) et les messages incomplets ; une livraison répétée du même message ne duplique ni la vente ni la confirmation de paiement ni une étape de commande. `PublicListingTests` vérifie la fiche publique (approuvée et vendue visibles sans connexion, en attente ou inconnue en 404, identifiant invalide en 400) ; côté site, `ListingPage.test.tsx`, `route.test.ts` et `listing.test.ts` couvrent la page de détail, les adresses et la conversion des annonces. `DemoDataSeederTests` vérifie que les données de démonstration respectent les règles du site (modération, longueurs, catégories existantes) et ne se chargent qu'une fois. Un petit utilitaire de test, `PurchaseFlowSupport`, évite de recopier la mise en vente et l'achat dans chaque test.

Les tests d'intégration utilisent une base H2 en mémoire, jamais les bases PostgreSQL : ils sont rapides et ne dépendent d'aucun service lancé.

## 2. Place des tests dans la CI/CD

Le workflow GitHub Actions se déclenche à chaque push, à chaque pull request (dont celles de Dependabot) et à la demande. Les jobs s'enchaînent : frontend (avec le test de bout en bout), tests et SonarCloud du service des annonces, tests du service de notifications, tests du service de paiement, scan Trivy, puis construction des quatre images Docker, chacune scannée par Trivy. Chaque job ne démarre que si le précédent est vert, et le CD ne publie les images qu'ensuite, sur `main` : il vérifie d'abord que la CI de ce commit exact est verte (y compris en lancement manuel), publie chaque image avec le SHA du commit pour seule étiquette, scanne l'image publiée (amd64 et arm64), la signe, puis réunit les quatre digests dans un manifeste de déploiement.

Un job « Test d'intégration » démarre toute la pile avec `docker compose` (PostgreSQL et Flyway, Keycloak, RabbitMQ, les trois services) puis joue `scripts/test-integration.sh` : connexion de vrais comptes à Keycloak, mise en vente, modération, achat avec paiement, carte refusée (402), double achat (409), une seule notification de vente, un seul paiement en base, accès refusés (sans jeton, utilisateur ordinaire, jeton d'utilisateur auprès du service de paiement). Il arrête aussi RabbitMQ pendant un achat, puis le redémarre : la notification de vente doit arriver quand même (boîte d'envoi). Les secrets de ce job sont générés à la volée et jetés avec la pile. Il vérifie ce que les tests de chaque service ne peuvent pas voir : que les services fonctionnent ensemble.

```mermaid
flowchart LR
    push(["push ou pull request"])

    subgraph fe["Job Frontend"]
        direction LR
        f1["Lint ESLint"] --> f2["Tests Vitest et couverture"] --> f3["Build Vite"]
    end

    subgraph cs["Job collection-service"]
        direction LR
        c1["Tests Java et JaCoCo"] --> c2["Tests frontend et couverture"] --> c3["Analyse SonarCloud"]
    end

    subgraph ns["Job notification-service"]
        direction LR
        n1["Tests Java et JaCoCo"]
    end

    subgraph sec["Job sécurité"]
        direction LR
        s1["Scan Trivy : dépendances, secrets, configuration"]
    end

    subgraph dk["Job Images Docker (3 images)"]
        direction LR
        d1["Build collection-service, notification-service, frontend"]
    end

    cd["Workflow CD : publication sur GHCR (main)"]

    push --> fe
    fe --> cs
    cs --> ns
    ns --> sec
    sec --> dk
    c3 --> gate{{"Quality Gate"}}
    dk --> cd
```

| Moment | Tests exécutés | Effet d'un échec |
|---|---|---|
| Sur le poste, avant de pousser | `./mvnw -B verify`, `npm run test:coverage`, `npm run lint` | corriger avant le push |
| À chaque push | tous les jobs ci-dessus | la CI devient rouge, le commit est signalé |
| Analyse SonarCloud sur `main` | conditions du Quality Gate sur le code nouveau (couverture, doublons, fiabilité, sécurité, maintenabilité) | le Quality Gate échoue |
| Pull request de Dependabot | mêmes jobs, sauf l'analyse Sonar (pas d'accès au secret) | la mise à jour n'est pas fusionnée |

## 3. Ce qui n'est pas encore testé

| Type de test | Pourquoi il serait utile | État |
|---|---|---|
| Charge et performance | Mesurer le temps de réponse du catalogue avec beaucoup d'annonces et d'utilisateurs | à faire |
| De bout en bout dans un navigateur | Rejouer le parcours complet : inscription, dépôt, validation par l'administrateur, catalogue | à faire |
| De contrat entre services | Garantir que les services comprennent toujours le jeton émis par Keycloak | fait : le test d'intégration utilise un vrai Keycloak |
| De résilience | Vérifier le comportement du site quand un service est arrêté | à faire |
| D'accessibilité automatisés | Détecter les défauts de contraste et de navigation au clavier à chaque push | à faire |

## 4. Règles de travail

- Chaque fonctionnalité arrive avec ses tests, dans le même ensemble de commits.
- Chaque bug corrigé reçoit un test qui empêche son retour. Exemples : le test du proxy de développement après l'oubli de `/api/admin`, les tests de codes HTTP après l'erreur 401 à la place du 409. Dernier exemple : le test `markReadKeepsTheTimeOfTheFirstRead` a échoué dans Docker (horloge de Linux à la nanoseconde, base à la microseconde) alors qu'il passait sur macOS ; le service tronque désormais l'heure à la microseconde. Un test qui n'échoue que dans un autre environnement est une raison de plus de lancer les tests dans Docker et en CI.
- Les accès simultanés sont testés pour de vrai : un achat et une modification lancés ensemble dans des transactions séparées, et une modification qui doit attendre le verrou d'un achat en cours (`ListingConcurrencyTests`).
- Les contrôles d'accès sont testés avec de vrais jetons signés, pas seulement avec des utilisateurs simulés.
- Les tests n'ont pas besoin de RabbitMQ : l'interrupteur `app.events.enabled=false` (fixé dans le `pom.xml` des deux services) empêche d'y publier ou d'y écouter, et le service de notifications est testé en appelant son écouteur directement. Un premier essai, qui désactivait seulement le démarrage de l'écoute, échouait quand Spring relançait un contexte de test mis en cache.
- Le Quality Gate de SonarCloud bloque l'acceptation d'un code insuffisamment testé : l'analyse porte sur les trois services et le site, et la CI attend son verdict (`sonar.qualitygate.wait`) avant de passer au vert.
- Le site a des seuils de couverture bloquants dans `frontend/vite.config.ts` (95 % des lignes, des instructions et des fonctions, 85 % des branches ; mesure du moment : 98 % et 90 %). Côté Java, chaque service a aussi un seuil bloquant dans son `pom.xml` (JaCoCo, phase `verify` : au moins 90 % des instructions couvertes ; mesure du moment : 98,3 % pour collection-service, 97,8 % pour notification-service, 97,6 % pour payment-service), en plus du contrôle de la couverture du code nouveau par le Quality Gate de SonarCloud.

## 4 bis. Exemple : le Quality Gate qui échoue

Après la livraison de l'écran d'achat, tous les jobs GitHub étaient verts mais le Quality Gate de SonarCloud échouait. L'interface publique de SonarCloud (`/api/qualitygates/project_status`) a donné la condition en cause : la **fiabilité du code nouveau** était notée C (il faut A), alors que la couverture (97,2 %), la duplication (0 %), la sécurité et la maintenabilité étaient bonnes. La cause : une promesse de chargement des catégories ni attendue ni terminée par un traitement d'erreur (`void` désormais, car les erreurs sont gérées dans `fetchCategories`).

Les autres remarques ont été traitées dans la foulée : groupes de filtres en `<fieldset>` (rôle natif), texte des libellés dans un `<span>`, `SyntheticEvent` au lieu de `FormEvent` déprécié, ternaire imbriqué extrait, constructeur de commande réduit de 10 à 4 paramètres.

Remarques volontairement laissées : les `!important` de la règle « mouvement réduit » (c'est la forme standard pour désactiver les animations, elles doivent gagner sur toutes les autres règles), la remarque « requête côté client » sur le catalogue (l'adresse est relative, sur le même site, et la catégorie et la recherche sont encodées) et l'usage de `java.util.Date` imposé par l'API d'AMQP pour l'horodatage d'un message.

## 5. Lancer les tests

```bash
# Services Java
cd backend/microservices/notification-service && ./mvnw -B verify
cd backend/microservices/collection-service && ./mvnw -B verify

# Frontend
cd frontend && npm run test:coverage
```
