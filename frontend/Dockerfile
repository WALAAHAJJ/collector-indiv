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
FROM nginxinc/nginx-unprivileged:1.28-alpine

COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template

# Où le site envoie /api : la gateway par défaut, ou chaque service directement (Kubernetes).
# Seules les variables API_* sont remplacées dans le modèle, les variables de nginx ($host…) restent intactes.
ENV API_COLLECTION_URL=http://gateway:8080 \
    API_NOTIFICATION_URL=http://gateway:8080 \
    NGINX_ENVSUBST_FILTER=^API_

EXPOSE 8080
