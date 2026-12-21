#!/usr/bin/env bash
# Rebuild the locally-built Docker images defined in infra/docker-compose.yml
# (api) and recreate their containers.
#
# Official images (postgres, redis, opensearch) are NOT touched; this only
# rebuilds services that use a `build:` block.
#
# Usage (from repo root / worktree root):
#   ./scripts/rebuild-local-images.sh              # build + recreate running containers
#   ./scripts/rebuild-local-images.sh --no-cache   # force a clean rebuild
#   ./scripts/rebuild-local-images.sh --build-only # build images, do not restart containers
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

COMPOSE=(docker compose -f infra/docker-compose.yml)
PROFILE=(--profile api)

# Services that declare a `build:` block in docker-compose.yml.
BUILD_SERVICES=(api)

NO_CACHE=0
BUILD_ONLY=0
for arg in "$@"; do
  case "$arg" in
    --no-cache) NO_CACHE=1 ;;
    --build-only) BUILD_ONLY=1 ;;
    -h|--help)
      sed -n '2,12p' "$0"
      exit 0
      ;;
    *)
      echo "Unknown argument: $arg" >&2
      exit 2
      ;;
  esac
done

BUILD_ARGS=()
if [[ "$NO_CACHE" -eq 1 ]]; then
  BUILD_ARGS+=(--no-cache)
fi

echo "==> Building local images: ${BUILD_SERVICES[*]}"
"${COMPOSE[@]}" "${PROFILE[@]}" build "${BUILD_ARGS[@]}" "${BUILD_SERVICES[@]}"

if [[ "$BUILD_ONLY" -eq 1 ]]; then
  echo "==> --build-only set; skipping container restart"
  exit 0
fi

# Only recreate containers that are currently running. If the profile has not
# been started yet, `up -d --no-deps` would start the target service without its
# healthy dependencies, so skip services that are not already up.
RECREATE=()
for svc in "${BUILD_SERVICES[@]}"; do
  # Container names follow the `container_name` field in compose; map them.
  case "$svc" in
    api) container="whartonto-api" ;;
    *) container="whartonto-${svc}" ;;
  esac
  status="$(docker inspect --format '{{.State.Status}}' "$container" 2>/dev/null || true)"
  if [[ "$status" == "running" ]]; then
    RECREATE+=("$svc")
  else
    echo "==> $svc is not running (state='${status:-absent}'); start the profile first with:"
    echo "    docker compose -f infra/docker-compose.yml --profile api up -d"
  fi
done

if [[ ${#RECREATE[@]} -eq 0 ]]; then
  echo "==> No running containers to recreate"
  exit 0
fi

echo "==> Recreating running containers: ${RECREATE[*]}"
# --no-deps: do not start/recreate dependencies (postgres, redis).
# --force-recreate: pick up the freshly built image.
"${COMPOSE[@]}" "${PROFILE[@]}" up -d --no-deps --force-recreate "${RECREATE[@]}"

echo "==> Done. Verify with:"
echo "    docker compose -f infra/docker-compose.yml --profile api ps"
