#!/usr/bin/env bash
# Test d'intégration : parcours complet sur la vraie pile (PostgreSQL, Flyway, Keycloak, RabbitMQ et les trois services).
#
# Prérequis : un fichier .env à la racine (voir .env.example) et la pile démarrée par `docker compose up -d --build`.
# Le test passe uniquement par les adresses publiques : Keycloak (8180) pour les jetons, la gateway (8090) pour l'API.
# Il ne touche qu'aux comptes et aux annonces qu'il crée lui-même (suffixe aléatoire).
set -euo pipefail

cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
source .env
set +a

KEYCLOAK="http://localhost:8180"
API="http://localhost:8090"
REALM="collector"
# Court : le nom des annonces ne doit pas ressembler à un numéro de téléphone (la modération le refuserait).
RUN="$RANDOM"
PASSWORD="Integration-${RUN}"
FAILURES=0

ok()   { echo "  ✓ $1"; }
fail() { echo "  ✗ $1"; FAILURES=$((FAILURES + 1)); }
step() { echo; echo "== $1"; }

# check "libellé" attendu obtenu
check() {
  if [ "$2" = "$3" ]; then ok "$1"; else fail "$1 (attendu : $2, obtenu : $3)"; fi
}

# wait_for "libellé" délai commande... : attend que la commande réussisse
wait_for() {
  local label="$1" timeout="$2"; shift 2
  local waited=0
  until "$@" >/dev/null 2>&1; do
    waited=$((waited + 3))
    if [ "$waited" -ge "$timeout" ]; then fail "$label : délai dépassé (${timeout}s)"; return 1; fi
    sleep 3
  done
  ok "$label"
}

# http MÉTHODE URL JETON [corps JSON] : affiche le code HTTP, le corps va dans /tmp/integration-body.json
http() {
  local method="$1" url="$2" token="$3" body="${4:-}"
  local args=(-s -o /tmp/integration-body.json -w '%{http_code}' -X "$method" "$url")
  [ -n "$token" ] && args+=(-H "Authorization: Bearer $token")
  [ -n "$body" ] && args+=(-H 'Content-Type: application/json' -d "$body")
  curl "${args[@]}"
}

body() { cat /tmp/integration-body.json; }

psql_in() { # psql_in service-base base requête
  docker compose exec -T "$1" psql -U "$POSTGRES_USER" -d "$2" -tAc "$3" | tr -d '[:space:]'
}

token_of() { # token_of utilisateur mot-de-passe
  curl -s "$KEYCLOAK/realms/$REALM/protocol/openid-connect/token" \
    -d grant_type=password -d client_id=collector-web \
    --data-urlencode "username=$1" --data-urlencode "password=$2" | jq -r '.access_token // empty'
}

# ---------------------------------------------------------------------------------------------------
step "1. La pile démarre (migrations Flyway, Keycloak, RabbitMQ, services)"

wait_for "Keycloak sert le realm collector" 240 curl -sf "$KEYCLOAK/realms/$REALM/.well-known/openid-configuration"
wait_for "collection-service répond" 180 curl -sf http://localhost:8081/actuator/health
wait_for "notification-service répond" 180 curl -sf http://localhost:8083/actuator/health
wait_for "la gateway répond" 60 curl -sf "$API/health"

check "migrations Flyway du service des annonces appliquées" "t" \
  "$(psql_in collection-db "$POSTGRES_DB" "select bool_and(success) from flyway_schema_history")"
check "migrations Flyway du service de notifications appliquées" "t" \
  "$(psql_in notification-db collector_notification "select bool_and(success) from flyway_schema_history")"
check "migrations Flyway du service de paiement appliquées" "t" \
  "$(psql_in payment-db collector_payment "select bool_and(success) from flyway_schema_history")"

# ---------------------------------------------------------------------------------------------------
step "2. Comptes de test dans Keycloak"

ADMIN_TOKEN_MASTER="$(curl -s "$KEYCLOAK/realms/master/protocol/openid-connect/token" \
  -d grant_type=password -d client_id=admin-cli \
  --data-urlencode "username=${KEYCLOAK_ADMIN_USER:-admin}" --data-urlencode "password=$KEYCLOAK_ADMIN_PASSWORD" \
  | jq -r '.access_token // empty')"
[ -n "$ADMIN_TOKEN_MASTER" ] && ok "connexion à la console d'administration" || { fail "connexion à la console d'administration"; exit 1; }

# Le client du site n'autorise pas la connexion par mot de passe (seulement le navigateur) : on l'active ici, dans cet
# environnement jetable, pour obtenir des jetons sans navigateur. La configuration versionnée n'est pas modifiée.
CLIENT_UUID="$(curl -s -H "Authorization: Bearer $ADMIN_TOKEN_MASTER" \
  "$KEYCLOAK/admin/realms/$REALM/clients?clientId=collector-web" | jq -r '.[0].id')"
curl -s -H "Authorization: Bearer $ADMIN_TOKEN_MASTER" "$KEYCLOAK/admin/realms/$REALM/clients/$CLIENT_UUID" \
  | jq '.directAccessGrantsEnabled = true' > /tmp/integration-client.json
CODE="$(curl -s -o /dev/null -w '%{http_code}' -X PUT -H "Authorization: Bearer $ADMIN_TOKEN_MASTER" \
  -H 'Content-Type: application/json' -d @/tmp/integration-client.json \
  "$KEYCLOAK/admin/realms/$REALM/clients/$CLIENT_UUID")"
check "connexion par mot de passe activée pour le test" "204" "$CODE"

create_user() {
  curl -s -o /dev/null -w '%{http_code}' -X POST -H "Authorization: Bearer $ADMIN_TOKEN_MASTER" \
    -H 'Content-Type: application/json' "$KEYCLOAK/admin/realms/$REALM/users" \
    -d "{\"username\":\"$1\",\"email\":\"$1@test.local\",\"firstName\":\"Test\",\"lastName\":\"$1\",\"enabled\":true,\"emailVerified\":true,\"credentials\":[{\"type\":\"password\",\"value\":\"$PASSWORD\",\"temporary\":false}]}"
}

SELLER="vendeur$RUN"; BUYER="acheteur$RUN"
check "création du vendeur" "201" "$(create_user "$SELLER")"
check "création de l'acheteur" "201" "$(create_user "$BUYER")"

SELLER_TOKEN="$(token_of "$SELLER" "$PASSWORD")"
BUYER_TOKEN="$(token_of "$BUYER" "$PASSWORD")"
ADMIN_TOKEN="$(token_of "$ADMIN_USERNAME" "$ADMIN_PASSWORD")"
[ -n "$SELLER_TOKEN" ] && ok "jeton du vendeur" || { fail "jeton du vendeur"; exit 1; }
[ -n "$BUYER_TOKEN" ]  && ok "jeton de l'acheteur" || { fail "jeton de l'acheteur"; exit 1; }
[ -n "$ADMIN_TOKEN" ]  && ok "jeton de l'administrateur" || { fail "jeton de l'administrateur"; exit 1; }


# ---------------------------------------------------------------------------------------------------
step "3. Contrôle d'accès"

check "sans jeton, l'achat est refusé" "401" "$(http POST "$API/api/orders" "" '{}')"
check "un utilisateur ordinaire n'accède pas à l'administration" "403" "$(http GET "$API/api/admin/orders" "$BUYER_TOKEN")"
check "le catalogue est public" "200" "$(http GET "$API/api/collectibles/catalog" "")"
PAYMENT_CONTAINER="$(docker compose ps -q payment-service)"
check "le service de paiement n'a aucun port publié sur la machine" "0" \
  "$(docker inspect "$PAYMENT_CONTAINER" | jq '[.[0].NetworkSettings.Ports[] | select(. != null)] | length')"

# Même depuis le réseau interne, le jeton d'un utilisateur ne donne pas accès au paiement (seul le compte de service du site).
PAYMENT_NETWORK="$(docker inspect -f '{{range $k, $v := .NetworkSettings.Networks}}{{$k}}{{end}}' "$PAYMENT_CONTAINER")"
check "un jeton d'utilisateur est refusé par le service de paiement, même depuis le réseau interne" "401" \
  "$(docker run --rm --network "$PAYMENT_NETWORK" curlimages/curl:8.11.1 -s -o /dev/null -w '%{http_code}' \
      -X POST http://payment-service:8080/api/payments -H "Authorization: Bearer $BUYER_TOKEN" \
      -H 'Content-Type: application/json' -d '{}')"

# ---------------------------------------------------------------------------------------------------
step "4. Mise en vente et modération"

CATEGORY="$(curl -s "$API/api/categories" | jq -r '.[0].name')"
listing() { # listing nom description prix
  jq -n --arg n "$1" --arg c "$CATEGORY" --arg d "$2" --argjson p "$3" \
    '{name:$n,category:$c,description:$d,price:$p,shippingCost:4.90,condition:"GOOD"}'
}

check "le vendeur crée une annonce" "201" "$(http POST "$API/api/collectibles" "$SELLER_TOKEN" "$(listing "Carte postale $RUN" "Carte ancienne en bon état" 20.00)")"
LISTING_ID="$(body | jq -r .id)"
check "annonce courante validée automatiquement" "APPROVED" "$(body | jq -r .status)"

http POST "$API/api/collectibles" "$SELLER_TOKEN" "$(listing "Autre carte $RUN" "Paiement par paypal uniquement" 15.00)" >/dev/null
check "une annonce contenant un terme interdit est refusée" "REJECTED" "$(body | jq -r .status)"
REJECTED_ID="$(body | jq -r .id)"

http POST "$API/api/collectibles" "$SELLER_TOKEN" "$(listing "Pièce rare $RUN" "Pièce de collection" 6000.00)" >/dev/null
check "une annonce à prix élevé attend la validation de l'administrateur" "PENDING_REVIEW" "$(body | jq -r .status)"
PENDING_ID="$(body | jq -r .id)"

check "l'administrateur valide l'annonce en attente" "200" "$(http POST "$API/api/admin/collectibles/$PENDING_ID/approve" "$ADMIN_TOKEN")"
check "l'annonce validée apparaît au catalogue public" "200" "$(http GET "$API/api/collectibles/catalog/$PENDING_ID" "")"

# ---------------------------------------------------------------------------------------------------
step "5. Achat : service des annonces, paiement et notifications ensemble"

purchase() { # purchase annonce numéro-de-carte
  jq -n --arg l "$1" --arg c "$2" \
    '{listingId:$l,cardNumber:$c,cardHolder:"Test Acheteur",expiry:"12/39",cvc:"123"}'
}

check "une annonce refusée ne s'achète pas" "404" "$(http POST "$API/api/orders" "$BUYER_TOKEN" "$(purchase "$REJECTED_ID" 4242424242424242)")"
check "le vendeur ne peut pas acheter sa propre annonce" "403" "$(http POST "$API/api/orders" "$SELLER_TOKEN" "$(purchase "$LISTING_ID" 4242424242424242)")"

check "une carte refusée donne 402" "402" "$(http POST "$API/api/orders" "$BUYER_TOKEN" "$(purchase "$LISTING_ID" 4000000000000002)")"
http GET "$API/api/collectibles/catalog/$LISTING_ID" "" >/dev/null
check "après un refus, l'annonce reste en vente" "APPROVED" "$(body | jq -r .status)"
check "après un refus, aucun paiement réussi n'est enregistré" "0" \
  "$(psql_in payment-db collector_payment "select count(*) from payments where status='SUCCEEDED'")"

check "l'achat avec une carte valide est accepté" "201" "$(http POST "$API/api/orders" "$BUYER_TOKEN" "$(purchase "$LISTING_ID" 4242424242424242)")"
ORDER_ID="$(body | jq -r .id)"
check "la commande est payée" "PAID" "$(body | jq -r .status)"
check "seuls les quatre derniers chiffres de la carte sont conservés" "4242" "$(body | jq -r .cardLast4)"
# La commission se prélève sur le vendeur : l'acheteur paie prix + livraison, le vendeur reçoit prix - commission + livraison.
check "l'acheteur paie le prix plus la livraison" "true" \
  "$(body | jq -r '(.buyerTotal == (.itemPrice + .shippingCost))')"
check "le vendeur reçoit le prix moins la commission, plus la livraison" "true" \
  "$(body | jq -r '(.sellerNet == (.itemPrice - .commission + .shippingCost))')"

check "un second achat de la même annonce donne 409" "409" "$(http POST "$API/api/orders" "$BUYER_TOKEN" "$(purchase "$LISTING_ID" 4242424242424242)")"
check "un seul paiement réussi en base (pas de double débit)" "1" \
  "$(psql_in payment-db collector_payment "select count(*) from payments where status='SUCCEEDED'")"
check "la commande référence ce paiement" "1" \
  "$(psql_in collection-db "$POSTGRES_DB" "select count(*) from purchase_orders where payment_id is not null")"

http GET "$API/api/collectibles/catalog/$LISTING_ID" "" >/dev/null
check "l'annonce achetée est marquée vendue" "SOLD" "$(body | jq -r .status)"

# ---------------------------------------------------------------------------------------------------
step "6. Événement RabbitMQ et notification (une seule)"

sold_notifications() {
  curl -s -H "Authorization: Bearer $SELLER_TOKEN" "$API/api/notifications" | jq '[.[] | select(.type=="ORDER_SOLD")] | length'
}
has_sale_notification() { [ "$(sold_notifications)" -ge 1 ]; }
wait_for "le vendeur reçoit la notification de vente" 90 has_sale_notification
sleep 5
check "une seule notification de vente (pas de doublon)" "1" "$(sold_notifications)"

# ---------------------------------------------------------------------------------------------------
step "7. Suite de la commande"

check "le vendeur expédie" "200" "$(http POST "$API/api/orders/$ORDER_ID/ship" "$SELLER_TOKEN")"
check "l'acheteur ne peut pas expédier" "403" "$(http POST "$API/api/orders/$ORDER_ID/ship" "$BUYER_TOKEN")"
check "l'acheteur confirme la réception" "200" "$(http POST "$API/api/orders/$ORDER_ID/deliver" "$BUYER_TOKEN")"
check "le reçu PDF est disponible pour l'acheteur" "200" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $BUYER_TOKEN" "$API/api/orders/$ORDER_ID/receipt")"

# ---------------------------------------------------------------------------------------------------
step "8. RabbitMQ arrêté pendant un achat : l'événement n'est pas perdu (boîte d'envoi)"

check "une seconde annonce est mise en vente" "201" "$(http POST "$API/api/collectibles" "$SELLER_TOKEN" "$(listing "Seconde carte $RUN" "Autre carte en bon état" 12.00)")"
SECOND_ID="$(body | jq -r .id)"
outbox_is_empty() { [ "$(psql_in collection-db "$POSTGRES_DB" "select count(*) from outbox_events where published_at is null")" = "0" ]; }
wait_for "tous les événements précédents sont envoyés" 60 outbox_is_empty

docker compose stop rabbitmq >/dev/null 2>&1
ok "RabbitMQ est arrêté"

check "l'achat réussit malgré RabbitMQ arrêté" "201" "$(http POST "$API/api/orders" "$BUYER_TOKEN" "$(purchase "$SECOND_ID" 4242424242424242)")"
check "l'événement de vente attend dans la boîte d'envoi" "true" \
  "$([ "$(psql_in collection-db "$POSTGRES_DB" "select count(*) from outbox_events where published_at is null and routing_key='order.paid'")" -ge 1 ] && echo true || echo false)"

docker compose start rabbitmq >/dev/null 2>&1
ok "RabbitMQ est redémarré"

two_sale_notifications() { [ "$(sold_notifications)" -ge 2 ]; }
wait_for "le vendeur reçoit la seconde notification de vente après le retour de RabbitMQ" 180 two_sale_notifications
sleep 5
check "toujours une notification par vente (pas de doublon)" "2" "$(sold_notifications)"
wait_for "la boîte d'envoi est vide" 30 outbox_is_empty

echo
if [ "$FAILURES" -eq 0 ]; then
  echo "Test d'intégration réussi."
else
  echo "Test d'intégration en échec : $FAILURES vérification(s) rouge(s)."
  exit 1
fi
