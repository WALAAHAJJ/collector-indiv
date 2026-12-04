# Image de PRODUCTION : le site est compilé une seule fois (code minifié, sans sources),
# puis servi par nginx. L'image finale ne contient ni Node, ni le code source, ni les dépendances.
FROM node:24-alpine AS build

WORKDIR /app

COPY package*.json ./
RUN npm ci

COPY index.html vite.config.ts tsconfig*.json ./
COPY public ./public
COPY src ./src

RUN npx vite build

# nginx sans privilèges : le serveur s'exécute avec un compte ordinaire, sur le port 8080.
# Version « mainline » de nginx, fixée par son digest pour que la construction soit reproductible
# (Dependabot propose les mises à jour). La branche 1.28 contenait des failles hautes ou critiques corrigées plus tard.
FROM nginxinc/nginx-unprivileged:alpine@sha256:b5047b9b76845eac124358373c6852377c52e4b05834a47647e955dd91cb8f1e

# Les paquets du système de base sont mis à jour à la construction : l'image publiée de nginx a toujours quelques
# semaines de retard, et le scan Trivy des images finales refuse les failles hautes ou critiques qui ont un correctif.
USER root
RUN apk upgrade --no-cache
USER nginx

COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template

# Où le site envoie /api : la gateway par défaut, ou chaque service directement (Kubernetes).
# Seules les variables API_* et le résolveur DNS sont remplacés dans le modèle, les variables de nginx ($host…) restent intactes.
# Les adresses sont données sans chemin (http://hôte:port).
ENV API_COLLECTION_URL=http://gateway:8080 \
    API_NOTIFICATION_URL=http://gateway:8080 \
    NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1 \
    NGINX_ENVSUBST_FILTER=^(API_|NGINX_LOCAL_RESOLVERS)

USER nginx
EXPOSE 8080
