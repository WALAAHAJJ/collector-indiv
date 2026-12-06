#!/bin/sh
# Tests de fumée après un déploiement : le site répond, l'API publique répond, les routes protégées refusent
# les visiteurs anonymes. Aucun compte ni secret n'est nécessaire.
#
#   sh smoke-test.sh https://collector.example.com https://auth.collector.example.com
#   sh smoke-test.sh http://frontend:5173 http://keycloak:8080        (dans le cluster, voir smoke-test-job.yaml)
#
# Le script attend jusqu'à 3 minutes que le site réponde (le temps que les pods démarrent), puis s'arrête en erreur
# au premier contrôle raté une fois le site joignable.
set -u

SITE=${1:?Usage : smoke-test.sh URL_DU_SITE [URL_DE_KEYCLOAK]}
AUTH=${2:-}
BODY=$(mktemp)
FAILS=0

status() { curl -s -o "$BODY" -w '%{http_code}' --max-time 10 "$1" 2>/dev/null || echo 000; }

check() { # check "libellé" code_attendu url
  code=$(status "$3")
  if [ "$code" = "$2" ]; then
    echo "  OK  $1"
  else
    echo "  KO  $1 (attendu $2, reçu $code)"
    FAILS=$((FAILS + 1))
  fi
}

echo "Attente du site ($SITE)..."
i=0
until [ "$(status "$SITE/healthz")" = "200" ] || [ "$(status "$SITE/")" = "200" ]; do
  i=$((i + 1))
  if [ "$i" -ge 60 ]; then
    echo "  KO  le site ne répond pas après 3 minutes"
    exit 1
  fi
  sleep 3
done

echo "Contrôles :"
check "la page d'accueil est servie" 200 "$SITE/"
check "les catégories sont publiques" 200 "$SITE/api/categories"

# Petit parcours : catalogue public, puis détail de la première annonce.
code=$(status "$SITE/api/collectibles/catalog")
if [ "$code" = "200" ]; then
  echo "  OK  le catalogue est public"
  ID=$(grep -o '"id":"[0-9a-f-]\{36\}"' "$BODY" | head -1 | cut -d'"' -f4)
  if [ -n "$ID" ]; then
    check "le détail d'une annonce du catalogue s'ouvre" 200 "$SITE/api/collectibles/catalog/$ID"
  else
    echo "  --  catalogue vide : détail d'annonce non vérifié"
  fi
else
  echo "  KO  le catalogue est public (attendu 200, reçu $code)"
  FAILS=$((FAILS + 1))
fi

# Sans jeton, les routes protégées doivent refuser : si elles répondaient 200, le contrôle d'accès serait cassé.
check "les commandes exigent une connexion" 401 "$SITE/api/orders"
check "les notifications exigent une connexion" 401 "$SITE/api/notifications"

if [ -n "$AUTH" ]; then
  check "Keycloak sert le realm collector" 200 "$AUTH/realms/collector/.well-known/openid-configuration"
fi

rm -f "$BODY"
if [ "$FAILS" -gt 0 ]; then
  echo "$FAILS contrôle(s) en échec."
  exit 1
fi
echo "Tous les contrôles sont passés."
