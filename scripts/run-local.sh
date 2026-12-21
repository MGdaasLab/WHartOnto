#!/usr/bin/env bash
# Minimal LOCAL-mode stack: postgres + redis + opensearch + api.
# Uses plain username/password login (admin/admin, analyst/analyst).
#
# If port 8080 is already held by another LOCAL API container (e.g. started by
# hand via `docker run`, like whartonto-api-local), that container is restarted
# instead of failing on the port conflict.
#
# Usage (from anywhere):
#   ./scripts/run-local.sh          # start / update everything
#   ./scripts/run-local.sh status   # container status + API health
#   ./scripts/run-local.sh down     # stop the stack (volumes are kept)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

COMPOSE=(docker compose -f infra/docker-compose.yml)
API_PORT=8080

# Name of the container currently publishing $API_PORT, if any.
port_owner() {
  docker ps --format '{{.Names}}\t{{.Ports}}' \
    | awk -v port=":${API_PORT}->" -F '\t' 'index($2, port) > 0 {print $1}'
}

case "${1:-up}" in
  up)
    echo "==> Starting dependencies (postgres, redis, opensearch)"
    "${COMPOSE[@]}" up -d postgres redis opensearch

    owner="$(port_owner || true)"
    if [[ -n "$owner" && "$owner" != "whartonto-api" ]]; then
      echo "==> Port ${API_PORT} is held by '$owner'; restarting it"
      docker restart "$owner"
    else
      echo "==> Building/starting api (LOCAL auth)"
      WHARTONTO_AUTH_STRATEGY=LOCAL \
        "${COMPOSE[@]}" --profile api up -d --build api
    fi

    echo
    echo "==> Stack is up (LOCAL mode)"
    echo "    API:      http://localhost:${API_PORT}  (admin/admin, analyst/analyst)"
    echo "    Swagger:  http://localhost:${API_PORT}/swagger-ui.html"
    echo "    Frontend: cd apps/web && npm run dev  ->  http://localhost:5173"
    echo
    echo "    Status:   ./scripts/run-local.sh status"
    echo "    Stop:     ./scripts/run-local.sh down"
    ;;
  status)
    "${COMPOSE[@]}" --profile api ps
    if curl -fsS "http://localhost:${API_PORT}/actuator/health"; then
      echo
    else
      echo "API not healthy (yet)"
    fi
    ;;
  down)
    "${COMPOSE[@]}" --profile api down
    ;;
  *)
    echo "Usage: $0 {up|status|down}" >&2
    exit 1
    ;;
esac
