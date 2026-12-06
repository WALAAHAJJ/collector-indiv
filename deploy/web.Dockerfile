# Construit le site (fichiers statiques) puis le sert avec Caddy, qui gère aussi HTTPS et les appels à l'API.
# Contexte de construction : la racine du dépôt.
FROM node:24-alpine AS build
WORKDIR /app

COPY frontend/package*.json ./
RUN npm ci

COPY frontend/index.html frontend/vite.config.ts frontend/tsconfig.json frontend/tsconfig.app.json frontend/tsconfig.node.json ./
COPY frontend/src ./src
COPY frontend/tests ./tests
COPY frontend/public ./public

# Adresse publique de Keycloak, figée dans le site au moment de la construction.
ARG VITE_KEYCLOAK_URL
ENV VITE_KEYCLOAK_URL=$VITE_KEYCLOAK_URL
RUN npm run build

# Caddy écoute sur les ports 80 et 443 : ce conteneur est le seul du projet à tourner en root (pas d'autre utilisateur
# dans l'image officielle ; les ports privilégiés l'exigent). Il ne contient que des fichiers statiques et le proxy.
FROM caddy:2-alpine
COPY --from=build /app/dist /srv
COPY deploy/Caddyfile /etc/caddy/Caddyfile
