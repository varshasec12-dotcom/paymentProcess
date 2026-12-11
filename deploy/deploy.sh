#!/usr/bin/env bash
# Runs on the EC2 server as ec2-user. deploy.yml sends it through AWS Systems Manager (SSM).
# Pulls the new image, swaps it in for the running container, and rolls back to the
# previous container if the new one doesn't answer on HTTPS within about 2 minutes.
#
# Usage: deploy.sh <image>
# The image on ghcr.io must be public (it holds no secrets: the env file and keystore stay on the server).
set -euo pipefail

IMAGE="$1"

APP="payflow-Container"
PREVIOUS="${APP}-previous"
NETWORK="payflow-net"
ENV_FILE="$HOME/payflow.env"
CERTS_DIR="$HOME/certs"
PORT=8443
HEALTH_URL="https://localhost:${PORT}/login.html"
HEALTH_TRIES=40   # x 3 seconds
HEALTH_WAIT=3

log() { echo "[deploy] $*"; }

for required in "$ENV_FILE" "$CERTS_DIR/keystore.p12"; do
    [ -e "$required" ] || { log "Missing $required on the server; nothing changed."; exit 1; }
done

# Optional: without it the app runs normally but POST /api/transactions/ask answers 503
if ! grep -q '^AI_API_KEY=.' "$ENV_FILE"; then
    log "Warning: AI_API_KEY is not set in $ENV_FILE; the statement assistant will be unavailable."
fi

if ! docker pull "$IMAGE"; then
    log "Could not pull $IMAGE; nothing changed. If it says 'denied', make the package public on GitHub."
    exit 1
fi

start_container() {
    docker run -d \
        --name "$APP" \
        --network "$NETWORK" \
        --restart unless-stopped \
        --env-file "$ENV_FILE" \
        -v "$CERTS_DIR:/app/certs" \
        -p "${PORT}:${PORT}" \
        "$1" >/dev/null
}

# Keep the current container (stopped) so it can be brought back if the new one fails
docker rm -f "$PREVIOUS" >/dev/null 2>&1 || true
if docker container inspect "$APP" >/dev/null 2>&1; then
    log "Stopping current container (kept as $PREVIOUS for rollback)"
    docker stop "$APP" >/dev/null
    docker rename "$APP" "$PREVIOUS"
fi

log "Starting $IMAGE"
start_container "$IMAGE"

healthy=false
for _ in $(seq 1 "$HEALTH_TRIES"); do
    if [ "$(docker inspect -f '{{.State.Running}}' "$APP" 2>/dev/null)" != "true" ]; then
        log "Container stopped while starting up"
        break
    fi
    code=$(curl -ks -o /dev/null -w '%{http_code}' "$HEALTH_URL" || true)
    if [ "$code" = "200" ]; then
        healthy=true
        break
    fi
    sleep "$HEALTH_WAIT"
done

if [ "$healthy" = true ]; then
    log "New version is up ($HEALTH_URL answered 200)"
    docker rm "$PREVIOUS" >/dev/null 2>&1 || true
    docker image prune -f >/dev/null
    exit 0
fi

log "New version did not become healthy. Last log lines:"
docker logs --tail 60 "$APP" 2>&1 || true
docker rm -f "$APP" >/dev/null 2>&1 || true
if docker container inspect "$PREVIOUS" >/dev/null 2>&1; then
    log "Rolling back to the previous container"
    docker rename "$PREVIOUS" "$APP"
    docker start "$APP" >/dev/null
fi
exit 1
