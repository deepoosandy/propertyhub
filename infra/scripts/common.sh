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

# rclone remote "media:" = the R2 media bucket with the backend's media-only token from .env.prod
# (R2_*), passed as environment variables so the secret never appears in argv or a config file.
# Sets MEDIA_BUCKET. PROPERTYHUB_R2_ENDPOINT overrides the endpoint (tests against an S3 server).
export_media_remote() {
  local name
  for name in R2_ACCOUNT_ID R2_ACCESS_KEY_ID R2_SECRET_ACCESS_KEY R2_MEDIA_BUCKET; do
    if [[ -z "$(env_value "$name")" ]]; then
      echo "Set $name in $ENV_FILE first." >&2
      exit 1
    fi
  done
  MEDIA_BUCKET="$(env_value R2_MEDIA_BUCKET)"
  export RCLONE_CONFIG_MEDIA_TYPE=s3
  export RCLONE_CONFIG_MEDIA_PROVIDER=Cloudflare
  export RCLONE_CONFIG_MEDIA_ENDPOINT="${PROPERTYHUB_R2_ENDPOINT:-https://$(env_value R2_ACCOUNT_ID).r2.cloudflarestorage.com}"
  RCLONE_CONFIG_MEDIA_ACCESS_KEY_ID="$(env_value R2_ACCESS_KEY_ID)"
  RCLONE_CONFIG_MEDIA_SECRET_ACCESS_KEY="$(env_value R2_SECRET_ACCESS_KEY)"
  export RCLONE_CONFIG_MEDIA_ACCESS_KEY_ID RCLONE_CONFIG_MEDIA_SECRET_ACCESS_KEY
  export RCLONE_CONFIG_MEDIA_NO_CHECK_BUCKET=true
}

# Variable names of the "media:" remote, for `docker run -e NAME` (values stay in the environment).
MEDIA_REMOTE_VARS=(RCLONE_CONFIG_MEDIA_TYPE RCLONE_CONFIG_MEDIA_PROVIDER RCLONE_CONFIG_MEDIA_ENDPOINT
  RCLONE_CONFIG_MEDIA_ACCESS_KEY_ID RCLONE_CONFIG_MEDIA_SECRET_ACCESS_KEY RCLONE_CONFIG_MEDIA_NO_CHECK_BUCKET)

# Same headers as the backend's uploads (R2Storage).
MEDIA_CACHE_CONTROL='Cache-Control: public, max-age=31536000, immutable'

# rclone for the off-site backup remote with BACKUP_RCLONE_FLAGS (environment wins over .env.prod),
# e.g. --drive-use-trash=false so deleted backups do not fill the Google Drive trash.
backup_rclone() {
  local flags=()
  read -r -a flags <<<"${BACKUP_RCLONE_FLAGS-$(env_value BACKUP_RCLONE_FLAGS)}"
  rclone "${flags[@]}" "$@"
}

# rclone image for jobs that need the media volume (photo backup/restore, R2 migration).
RCLONE_IMAGE="rclone/rclone:1.76.1"

# Docker volume holding the photos: compose project (COMPOSE_PROJECT_NAME, else `name:` in the
# compose file) + volume "media", looked up by the labels Compose puts on it.
media_volume() {
  local project volume
  project="${COMPOSE_PROJECT_NAME:-$(compose config 2>/dev/null | awk '$1 == "name:" { print $2; exit }')}"
  volume="$(docker volume ls -q --filter "label=com.docker.compose.project=$project" \
    --filter label=com.docker.compose.volume=media | head -n 1)"
  if [[ -z "$volume" ]]; then
    echo "No media volume found for compose project '$project' (has the stack run once?)." >&2
    exit 1
  fi
  printf '%s' "$volume"
}

# Exit code of backup.sh when everything worked but a disk is fuller than DISK_WARN_PERCENT.
BACKUP_DISK_WARNING=3
