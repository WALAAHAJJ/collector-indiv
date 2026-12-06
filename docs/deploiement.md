# Mettre Collector en ligne

Ce guide installe le site sur **un seul serveur**, avec HTTPS automatique. Une fois fini, le site s'ouvre depuis n'importe quel navigateur à l'adresse `https://votre-domaine`.

Les fichiers de cette installation sont dans le dossier [`deploy/`](../deploy). Le fichier `compose.yaml` à la racine reste celui du développement.

## Ce qu'il faut acheter

| Quoi | Ordre de grandeur | Remarque |
|---|---|---|
| Un serveur Linux (VPS), Ubuntu 24.04 | 4 à 8 € par mois | Au moins **4 Go de mémoire** et 2 processeurs : les trois services Java et Keycloak sont gourmands |
| Un nom de domaine | 10 à 15 € par an | `.fr` ou `.com`, chez n'importe quel registrar |

Les prix varient selon les fournisseurs : vérifiez-les avant d'acheter.

## Étape par étape

### 1. Faire pointer le domaine vers le serveur

Chez le fournisseur du domaine, créez **deux enregistrements DNS de type A** vers l'adresse IP du serveur :

| Nom | Type | Valeur |
|---|---|---|
| `@` (ou `collector`) | A | adresse IP du serveur |
| `auth` (ou `auth.collector`) | A | adresse IP du serveur |

Le premier est le site, le second est Keycloak (la connexion). Avec le domaine `monsite.fr`, vous aurez `monsite.fr` et `auth.monsite.fr`. La propagation prend de quelques minutes à quelques heures : `ping auth.monsite.fr` doit répondre l'adresse du serveur.

### 2. Préparer le serveur

Connectez-vous (`ssh root@adresse-du-serveur`), puis :

```bash
apt update && apt upgrade -y

# Pare-feu : seuls SSH, HTTP et HTTPS sont ouverts
ufw allow 22 && ufw allow 80 && ufw allow 443 && ufw allow 443/udp && ufw --force enable

# Un peu de mémoire de secours
fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
echo '/swapfile none swap sw 0 0' >> /etc/fstab

# Docker
curl -fsSL https://get.docker.com | sh
```

### 3. Récupérer le projet et le configurer

```bash
git clone https://github.com/WALAAHAJJ/collector-indiv.git
cd collector-indiv/deploy
cp .env.example .env
nano .env
```

Dans `.env`, renseignez :

- `DOMAIN` : votre domaine (par exemple `monsite.fr`, sans `https://`) ;
- `ACME_EMAIL` : votre adresse e-mail (pour les certificats) ;
- tous les mots de passe : remplacez chaque `change-me` par une valeur longue et différente (`openssl rand -hex 32` en génère une, notamment pour `PAYMENT_CLIENT_SECRET`) ;
- `ADMIN_USERNAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD` : le compte administrateur du site ;
- `DEMO_DATA=true` au premier lancement pour avoir un catalogue rempli (42 annonces), `false` sinon.

### 4. Lancer

```bash
./prepare.sh                     # adapte la configuration de Keycloak à votre domaine
docker compose up -d --build     # la construction prend 10 à 15 minutes la première fois
docker compose ps                # tous les services doivent être « running » ou « healthy »
```

Au premier démarrage, Caddy obtient tout seul les certificats HTTPS. Ouvrez `https://votre-domaine` : le site s'affiche. Gardez `prepare.sh` en tête : il faut le relancer si vous changez de domaine.

### 5. Vérifier

- Le site s'ouvre en HTTPS, le catalogue est rempli.
- « Se connecter » redirige vers `https://auth.votre-domaine`, puis revient sur le site.
- Un achat avec la carte `4242 4242 4242 4242` aboutit, la cloche notifie le vendeur.

Les contrôles qui ne demandent aucun compte sont automatisés par les tests de fumée (site, catalogue public, routes protégées, Keycloak) :

```bash
sh ../gitops/prod/smoke-test.sh https://votre-domaine https://auth.votre-domaine
```

Le script s'arrête en erreur (code 1) au premier contrôle raté : il peut être lancé après chaque mise à jour.

## Au quotidien

```bash
cd collector-indiv/deploy
git pull && docker compose up -d --build      # mettre à jour après une modification
docker compose logs -f collection-service     # suivre les logs d'un service
docker compose restart web                    # relancer le proxy HTTPS
docker compose down                           # arrêter (les données sont gardées)
```

Les bases de données sont dans des volumes Docker : elles survivent aux mises à jour. `docker compose down -v` les **efface**.

### Sauvegarde des bases

```bash
mkdir -p ~/sauvegardes
for db in collection-db:collector_collection notification-db:collector_notification payment-db:collector_payment keycloak-db:keycloak; do
  service=${db%%:*}; name=${db##*:}
  docker compose exec -T "$service" pg_dump -U collector "$name" > ~/sauvegardes/"$name"-$(date +%F).sql
done
```

À mettre dans une tâche planifiée (`crontab -e`) pour une sauvegarde quotidienne, et à copier hors du serveur.

## Console d'administration de Keycloak

Elle est **bloquée depuis Internet** (erreur 403 sur `/admin` du sous-domaine `auth`) : c'est voulu. Pour l'ouvrir ponctuellement, retirez les trois lignes `@console` / `respond` dans `deploy/Caddyfile`, lancez `docker compose up -d --build web`, faites ce qu'il faut, puis remettez-les.

## Précautions avant de partager le lien

- Les cartes sont des cartes de test : aucun argent ne bouge, mais le site est public.
- L'inscription est ouverte : n'importe qui peut créer un compte et déposer des annonces. Elles sont contrôlées automatiquement, et l'administrateur valide celles au-dessus de 5 000 €.
- Utilisez des mots de passe longs et uniques, surtout pour `ADMIN_PASSWORD` et `KEYCLOAK_ADMIN_PASSWORD`.
- Le fichier `deploy/.env` ne doit jamais être versionné ni envoyé (il est ignoré par Git).

## Dépannage

| Symptôme | Cause probable |
|---|---|
| Le navigateur affiche une erreur de certificat | Le DNS n'est pas encore propagé, ou les ports 80 et 443 sont fermés. Voir `docker compose logs web` |
| La connexion boucle ou affiche « Invalid redirect URI » | `./prepare.sh` n'a pas été lancé après avoir changé `DOMAIN` : relancez-le, puis `docker compose up -d --force-recreate keycloak`. Le realm n'est importé qu'au premier démarrage : pour repartir de zéro, `docker compose down -v` |
| Erreurs 401 après connexion | Le domaine du fichier `.env` ne correspond pas à celui utilisé dans le navigateur |
| Un service redémarre en boucle | Mémoire insuffisante : vérifiez `free -h` et `docker compose logs <service>` |
