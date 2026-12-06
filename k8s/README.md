# Déploiement Kubernetes

Les mêmes services que `compose.yaml`, décrits pour Kubernetes. Les images viennent de GitHub Container Registry
(`ghcr.io/walaahajj/collector-indiv/...`), publiées par le workflow CD. Les manifestes n'indiquent aucune étiquette
(`latest` n'existe plus) : une image se déploie par son **digest**, donné par le manifeste de la livraison.

| Fichier | Contenu |
|---|---|
| `namespace.yaml` | espace de noms `collector` |
| `config.yaml` | réglages (annonces de démonstration) |
| `databases.yaml` | 4 bases PostgreSQL (StatefulSet + volume de 1 Go chacune) |
| `rabbitmq.yaml` | RabbitMQ |
| `keycloak.yaml` | Keycloak (le realm est importé depuis un ConfigMap) |
| `services.yaml` | collection-service, notification-service, payment-service |
| `frontend.yaml` | interface web |

Chaque service a une sonde de démarrage, de disponibilité et de vie (`/actuator/health/liveness` et `/actuator/health/readiness` pour les services qui utilisent RabbitMQ : une panne de RabbitMQ n'y retire pas le service du trafic, elle reste visible dans `/actuator/health`), des limites de mémoire
des capacités Linux retirées, un utilisateur sans privilèges (jamais root) et, quand l'image le permet, un système de fichiers en lecture seule (les dossiers qui doivent rester inscriptibles sont des volumes temporaires). Le scan Trivy du CD analyse ces manifestes ; les deux exceptions (Keycloak et RabbitMQ) sont justifiées dans `.trivyignore.yaml`.

## Lancer sur sa machine

Prérequis : un cluster local (Docker Desktop avec Kubernetes activé, minikube ou kind) et `kubectl`.
Les images doivent être publiques sur GitHub (Packages, réglage de visibilité).

```bash
# 1. Espace de noms, secrets (mêmes valeurs que le fichier .env) et realm Keycloak
kubectl apply -f k8s/namespace.yaml
kubectl -n collector create secret generic collector-secrets --from-env-file=.env
kubectl -n collector create configmap keycloak-realm --from-file=keycloak/realm-collector.json

# Le fichier .env doit contenir PAYMENT_CLIENT_SECRET (voir .env.example), lu par Keycloak et collection-service.

# 2. Tout le reste, avec les digests exacts d'une livraison (voir « Déployer une livraison » plus bas)
kubectl apply -k /tmp/k8s-deploy

# 3. Suivre le démarrage (2 à 3 minutes)
kubectl -n collector get pods -w

# 4. Ouvrir le site (deux terminaux)
kubectl -n collector port-forward svc/frontend 5173:5173
kubectl -n collector port-forward svc/keycloak 8180:8080
```

Le site est alors sur http://localhost:5173 et Keycloak sur http://localhost:8180, comme avec Docker Compose.

## Déployer une livraison

Chaque livraison du CD (commit de `main` dont la CI est verte) publie les quatre images avec le SHA du commit pour seule
étiquette, les scanne avec Trivy (amd64 et arm64), les signe avec Cosign, puis dépose un manifeste de déploiement
(`images-manifest.json` et `kustomize-images.yaml`) dans les artefacts du run. Le manifeste n'existe que si les quatre
images sont publiées, scannées et signées.

```bash
gh run list --workflow CD --limit 5                       # repérer la livraison voulue
gh run download <id-du-run> -n deploiement-<sha> -D /tmp/livraison

rm -rf /tmp/k8s-deploy && cp -r k8s /tmp/k8s-deploy
cat /tmp/livraison/kustomize-images.yaml >> /tmp/k8s-deploy/kustomization.yaml
kubectl apply -k /tmp/k8s-deploy
```

Chaque image est alors `ghcr.io/...@sha256:...` : ce qui tourne est exactement ce qui a été testé, scanné et signé,
même si quelqu'un publie ensuite une autre image sous la même étiquette.

## Livraison continue : Kyverno et Argo CD

Deux outils du cluster (installés une fois, ils ne font pas partie des manifestes de l'application) ferment la chaîne
entre le CD et ce qui tourne. Aucun cluster n'est fourni avec le projet : les fichiers sont validés par la CI
(schémas Kubernetes, Kyverno et Argo CD) mais pas exécutés.

**1. Seules les images signées par le CD sont acceptées (Kyverno).**
[`cluster/kyverno-verify-images.yaml`](cluster/kyverno-verify-images.yaml) est une politique qui, à la création de
chaque pod de l'espace de noms `collector`, vérifie la signature Cosign du digest de l'image. La signature « keyless »
du CD porte l'identité du workflow `cd.yml` de ce dépôt sur `main` (émetteur GitHub Actions, journal public Rekor) :
une image non signée, signée par un autre workflow ou construite à la main est refusée.

```bash
helm repo add kyverno https://kyverno.github.io/kyverno/ && helm install kyverno kyverno/kyverno -n kyverno --create-namespace
kubectl apply -f k8s/cluster/kyverno-verify-images.yaml
```

**2. Le cluster se synchronise depuis le dépôt (Argo CD).**
[`cluster/argocd-application.yaml`](cluster/argocd-application.yaml) demande à Argo CD de surveiller
`gitops/prod` sur `main` : les manifestes de `k8s/` plus les digests de la livraison choisie. Une modification
faite à la main dans le cluster est annulée, ce qui n'est plus dans le dépôt est supprimé.

```bash
kubectl create namespace argocd && kubectl apply -n argocd -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml
kubectl apply -f k8s/cluster/argocd-application.yaml
```

Les secrets (`collector-secrets`) et le realm Keycloak (`keycloak-realm`) se créent à la main comme dans « Lancer sur sa
machine » : ils ne sont pas dans le dépôt.

**3. Déployer = une pull request.** Le CD ne pousse rien dans le cluster ni dans `main` : il dépose le manifeste des
digests. Pour livrer, on recopie ces digests dans `gitops/prod/kustomization.yaml` par une pull request normale
(revue, CI), et Argo CD déploie à la fusion. Revenir en arrière, c'est annuler cette pull request.

```bash
git switch -c livraison
scripts/update-digests.sh              # digests du dernier CD réussi (ou : scripts/update-digests.sh 47304428393)
git add gitops/prod/kustomization.yaml && git commit -m "Livraison : mise à jour des digests" && git push -u origin livraison
```

**4. Tests de fumée après chaque déploiement.** Une fois la synchronisation terminée, Argo CD lance le Job
[`smoke-test`](../gitops/prod/smoke-test-job.yaml) (hook `PostSync`) qui exécute
[`smoke-test.sh`](../gitops/prod/smoke-test.sh) : le site répond, le catalogue public s'ouvre et son premier détail
aussi, les commandes et les notifications refusent un visiteur anonyme, Keycloak sert le realm. Si un contrôle échoue,
la synchronisation apparaît en échec dans Argo CD. Le même script vérifie un serveur en ligne (voir
[docs/deploiement.md](../docs/deploiement.md)).

## Commandes utiles

```bash
kubectl -n collector scale deployment/payment-service --replicas=3   # monter en charge
kubectl -n collector logs deploy/collection-service                  # journaux
kubectl -n collector rollout restart deploy/collection-service       # redémarrer les pods (même digest)
kubectl delete namespace collector                                   # tout supprimer
```

## Limites assumées

- Keycloak tourne en mode développement (HTTP), comme dans Compose.
- Le service de paiement n'est joignable que par collection-service (NetworkPolicy, appliquée si le réseau du cluster
  les gère) et exige de toute façon le jeton de service de collection-service.
- Le service des annonces reste à une seule copie : les annonces de démonstration ne doivent être créées qu'une fois.
