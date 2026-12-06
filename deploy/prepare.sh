#!/bin/sh
# Prépare le déploiement : adapte la configuration de Keycloak à l'adresse publique du site.
# À lancer depuis le dossier deploy/, après avoir créé le fichier .env.
set -eu

cd "$(dirname "$0")"

if [ ! -f .env ]; then
  echo "Fichier .env introuvable : copiez .env.example en .env et remplissez-le." >&2
  exit 1
fi

DOMAIN=$(grep '^DOMAIN=' .env | cut -d= -f2-)
if [ -z "$DOMAIN" ] || [ "$DOMAIN" = "collector.example.com" ]; then
  echo "Renseignez DOMAIN dans le fichier .env (votre vrai nom de domaine)." >&2
  exit 1
fi

if grep -q 'change-me' .env; then
  echo "Remplacez toutes les valeurs « change-me » du fichier .env." >&2
  exit 1
fi

# Le realm de développement autorise http://localhost:5173 ; en ligne, c'est l'adresse HTTPS du site.
sed "s#http://localhost:5173#https://$DOMAIN#g" ../keycloak/realm-collector.json > realm-collector.json
echo "Configuration Keycloak générée pour https://$DOMAIN"
