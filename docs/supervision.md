# Supervision avec Coroot

Coroot est un outil de supervision open source (licence Apache 2.0). Il affiche en direct la carte des services, leurs temps de réponse, leurs erreurs et leurs journaux, sans modifier le code de l'application. Il collecte ses données avec eBPF, une fonction du noyau Linux.

Il est facultatif : l'application fonctionne sans lui. Il se lance à part, dans son propre fichier Compose, pour ne pas alourdir le démarrage habituel.

## Installation

Le fichier Compose officiel n'est pas copié dans ce dépôt : il est téléchargé depuis le projet Coroot, ce qui évite de figer une version qui vieillit.

```
mkdir -p supervision
curl -fsSL https://raw.githubusercontent.com/coroot/coroot/main/deploy/docker-compose.yaml -o supervision/compose.yaml
docker compose -f supervision/compose.yaml up -d
```

Le dossier `supervision/` est ignoré par Git. Relire le fichier téléchargé avant de le lancer est une bonne habitude : il démarre des conteneurs avec des droits élevés.

L'interface est ensuite sur `http://localhost:8080`. Pour tout arrêter : `docker compose -f supervision/compose.yaml down`.

## Ce qu'on y regarde

- La carte des services : qui appelle qui (site, gateway, annonces, paiement, notifications, RabbitMQ, bases).
- Pour chaque service : temps de réponse, taux d'erreurs, utilisation du processeur et de la mémoire.
- Les journaux regroupés par motif, pour repérer une erreur qui se répète.

## Limites

- Coroot a besoin d'un noyau Linux récent avec eBPF. Sous Docker Desktop (Mac ou Windows), les conteneurs tournent dans une machine virtuelle Linux : le fonctionnement complet n'est pas garanti et n'a pas été vérifié ici. Sur un serveur Linux, c'est le cas d'usage prévu.
- Il ajoute plusieurs conteneurs (ClickHouse, Prometheus, agents) : prévoir de la mémoire en plus, surtout sur un petit serveur.
- Pour une supervision plus légère, les services exposent déjà `/actuator/health`. Prometheus et Grafana sont l'alternative classique.

## Constats en local

Test réalisé avec la pile Collector et Coroot lancées côte à côte sur Docker Desktop (macOS) :

- **Détectés automatiquement** : la passerelle, les trois services Java, Keycloak, RabbitMQ et les quatre bases PostgreSQL, sans modification du code ni instrumentation.
- **Carte des services** : les flux réels sont reconstitués (passerelle vers collection et notifications, services vers leurs bases, publication et consommation des événements RabbitMQ, appels vers Keycloak).
- **Mesures disponibles** : latence et nombre de connexions par service.
- **Mesures non remontées** : CPU, mémoire, disque et I/O restent vides. Docker Desktop n’expose pas les cgroups des conteneurs à l’agent. Sur un serveur Linux, ces mesures seraient disponibles.
- **Bruit** : les autres conteneurs de la machine apparaissent aussi ; filtrer sur « collector » dans la recherche.
