#!/bin/bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$ROOT_DIR/Backend"
RUN_DIR="${TMPDIR:-/tmp}/flashtix-backend"

for command in java mvn docker curl lsof grep; do
    command -v "$command" >/dev/null 2>&1 || { echo "Commande manquante : $command" >&2; exit 1; }
done
[ -f "$BACKEND_DIR/pom.xml" ] || { echo "Backend/pom.xml introuvable" >&2; exit 1; }
docker info >/dev/null 2>&1 || { echo "Démarrez Docker Desktop puis relancez ce script." >&2; exit 1; }
mkdir -p "$RUN_DIR"

echo "Démarrage de l’infrastructure Docker…"
docker compose -f "$ROOT_DIR/docker-compose.yml" up -d

http_ready() {
    local response
    response=$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 3 "$1") || return 1
    [ "$response" = "${2:-200}" ]
}

wait_http() {
    local url="$1" name="$2" expected="${3:-200}" attempts=0
    until http_ready "$url" "$expected"; do
        attempts=$((attempts + 1))
        if [ "$attempts" -ge 120 ]; then
            echo "Délai dépassé pour $name ($url). Consultez $RUN_DIR." >&2
            return 1
        fi
        sleep 2
    done
}

# Les conteneurs peuvent être démarrés avant que leurs dépendances soient prêtes.
for container in postgres-catalog postgres-booking postgres-inventory postgres-payment; do
    attempts=0
    until docker exec "$container" pg_isready -U user >/dev/null 2>&1; do
        attempts=$((attempts + 1))
        [ "$attempts" -lt 120 ] || { echo "$container indisponible" >&2; exit 1; }
        sleep 2
    done
done
attempts=0
until docker exec flashtix-redis redis-cli ping 2>/dev/null | grep -q PONG; do
    attempts=$((attempts + 1))
    [ "$attempts" -lt 120 ] || { echo "Redis indisponible" >&2; exit 1; }
    sleep 2
done
wait_http "http://localhost:8180/realms/master/.well-known/openid-configuration" "Keycloak"
if ! curl --silent --fail --max-time 5 http://localhost:8180/realms/flashtix/.well-known/openid-configuration >/dev/null; then
    echo "Le realm Keycloak flashtix doit être initialisé avant de lancer les services." >&2
    echo "Dans FlashTix-UI, exécutez : node tools/keycloak/install.mjs" >&2
    exit 1
fi
attempts=0
until [ "$(docker inspect -f '{{.State.Status}}' kafka-init)" = exited ]; do
    attempts=$((attempts + 1))
    [ "$attempts" -lt 120 ] || { echo "Initialisation Kafka trop longue" >&2; exit 1; }
    sleep 2
done
[ "$(docker inspect -f '{{.State.ExitCode}}' kafka-init)" = 0 ] || {
    docker logs kafka-init >&2
    exit 1
}

echo "Compilation des services…"
(cd "$BACKEND_DIR" && mvn -q -DskipTests package org.apache.maven.plugins:maven-dependency-plugin:3.6.1:build-classpath -Dmdep.outputFile=target/cp.txt)

start_service() {
    local module="$1" port="$2" main_class="$3" probe="$4" expected="${5:-200}"
    local name="${module##*/}" pid log_file="$RUN_DIR/${module##*/}.log"
    if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
        echo "Port $port déjà occupé ($name). Vérification de ${probe}…"
        wait_http "$probe" "$name" "$expected"
        return
    fi
    echo "Démarrage de $name sur ${port}…"
    (
        cd "$BACKEND_DIR/$module"
        export CONFIG_REPO="$BACKEND_DIR/config-repo"
        # Les services lancés sur le même Mac se joignent via la boucle locale.
        export EUREKA_INSTANCE_HOSTNAME="${EUREKA_INSTANCE_HOSTNAME:-localhost}"
        export EUREKA_INSTANCE_IP_ADDRESS="${EUREKA_INSTANCE_IP_ADDRESS:-127.0.0.1}"
        export EUREKA_INSTANCE_PREFER_IP_ADDRESS="${EUREKA_INSTANCE_PREFER_IP_ADDRESS:-true}"
        exec nohup java -Xmx192m -Xss512k -XX:+UseSerialGC \
            -cp "target/classes:$(cat target/cp.txt)" "$main_class"
    ) >"$log_file" 2>&1 < /dev/null &
    pid=$!
    echo "$pid" > "$RUN_DIR/$name.pid"
    local attempts=0
    until http_ready "$probe" "$expected"; do
        if ! kill -0 "$pid" 2>/dev/null; then
            echo "Échec du démarrage de $name. Journal : $log_file" >&2
            tail -n 25 "$log_file" >&2
            return 1
        fi
        attempts=$((attempts + 1))
        [ "$attempts" -lt 120 ] || { echo "$name indisponible. Journal : $log_file" >&2; return 1; }
        sleep 2
    done
    echo "$name prêt."
}

start_service config-server 8888 ma.flashtix.config.ConfigServerApplication http://localhost:8888/catalog-service/default
start_service eureka-server 8761 ma.flashtix.eureka.EurekaServerApplication http://localhost:8761/
start_service services/catalog-service 8081 ma.flashtix.catalog.CatalogServiceApplication http://localhost:8081/actuator/health
start_service services/inventory-service 8083 ma.flashtix.inventory.InventoryServiceApplication http://localhost:8083/actuator/health
start_service services/booking-service 8082 ma.flashtix.booking.BookingServiceApplication http://localhost:8082/api/bookings/me 401
start_service services/payment-service 8085 ma.flashtix.payment.PaymentServiceApplication http://localhost:8085/actuator/health
start_service services/waiting-room-service 8087 ma.flashtix.waitingroom.WaitingRoomServiceApplication http://localhost:8087/actuator/health
start_service services/notification-service 8086 ma.flashtix.notification.NotificationServiceApplication http://localhost:8086/actuator/health
start_service api-gateway 8080 ma.flashtix.gateway.ApiGatewayApplication http://localhost:8080/api/events

echo "Backend démarré. Gateway : http://localhost:8080 — journaux : $RUN_DIR"
