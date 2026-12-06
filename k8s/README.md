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
et des capacités Linux retirées.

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
