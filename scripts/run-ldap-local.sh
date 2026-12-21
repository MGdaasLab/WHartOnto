#!/usr/bin/env bash
# Start local dependencies, then run the API with the LDAP directory backend
# under the LOCAL strategy (WHONTO-104).
#
# Directory users (uid under ou=People) authenticate via LDAP bind and are
# provisioned just-in-time; local accounts (admin/admin) keep database
# credentials. See .env.ldap.local for the connection parameters.
#
# Usage (from repo root):
#   ./scripts/run-ldap-local.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

COMPOSE=(docker compose -f infra/docker-compose.yml)

echo "==> Starting postgres, redis, opensearch"
"${COMPOSE[@]}" up -d postgres redis opensearch

ENV_FILE="${ROOT}/.env.ldap.local"
if [[ ! -f "$ENV_FILE" ]]; then
  echo "Missing $ENV_FILE — create it with WHARTONTO_AUTH_LDAP_* values" >&2
  exit 1
fi

echo "==> Loading $ENV_FILE"
set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

echo "==> Starting API (strategy=${WHARTONTO_AUTH_STRATEGY}, ldap=${WHARTONTO_AUTH_LDAP_ENABLED:-false})"
cd "$ROOT/services/api"
exec mvn spring-boot:run
