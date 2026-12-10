#!/usr/bin/env bash
# Shared helpers for the deploy scripts (sourced, not run).
# shellcheck disable=SC2034
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# PROPERTYHUB_ENV_FILE overrides the settings file (e.g. for a test run).
ENV_FILE="${PROPERTYHUB_ENV_FILE:-$REPO_DIR/infra/.env.prod}"
COMPOSE_FILE="$REPO_DIR/infra/docker-compose.prod.yml"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "Missing $ENV_FILE (copy infra/.env.prod.example and fill it in)." >&2
  exit 1
fi

# Read one KEY=value from .env.prod without executing the file.
env_value() {
  local line
  line="$(grep -E "^$1=" "$ENV_FILE" | tail -n 1 || true)"
  printf '%s' "${line#*=}"
}

compose() {
  docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
}

log() {
  printf '[%s] %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*"
}
