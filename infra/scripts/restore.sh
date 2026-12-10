#!/usr/bin/env bash
# Restore a backup made by backup.sh. Replaces ALL current data.
#   infra/scripts/restore.sh /var/backups/propertyhub/db-20270101T023000Z.sql.gz [/var/backups/propertyhub/media-20270101T023000Z.tar.gz]
#   infra/scripts/restore.sh --list                                        # backups in BACKUP_REMOTE
#   infra/scripts/restore.sh db-20270101T023000Z.sql.gz [media-...tar.gz]  # not on disk: fetched from BACKUP_REMOTE
#   infra/scripts/restore.sh --r2-media [--apply]                           # photos back into the R2 bucket
# The media archive restores the local volume only; with R2 photos also run --r2-media.
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BACKUP_DIR="$(env_value BACKUP_DIR)"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/propertyhub}"
BACKUP_REMOTE="$(env_value BACKUP_REMOTE)"

# Photos back into the R2 bucket (MEDIA_STORAGE=r2): copies BACKUP_REMOTE/media/current with the
# backend's media token (R2_* in .env.prod). Never deletes; dry run unless --apply.
if [[ "${1:-}" == "--r2-media" ]]; then
  [[ -n "$BACKUP_REMOTE" ]] || { echo "BACKUP_REMOTE is not set." >&2; exit 1; }
  export_media_remote
  args=(copy "$BACKUP_REMOTE/media/current" "media:$MEDIA_BUCKET" --header-upload "$MEDIA_CACHE_CONTROL" --stats-one-line -v)
  if [[ "${2:-}" != "--apply" ]]; then
    log "Dry run: photos that would be copied back to $MEDIA_BUCKET (nothing is changed)"
    rclone "${args[@]}" --dry-run </dev/null
    log "Run again with --r2-media --apply to copy."
    exit 0
  fi
  log "Copying photos from $BACKUP_REMOTE/media/current to $MEDIA_BUCKET"
  rclone "${args[@]}" </dev/null
  log "Photo restore done (deleted photos of the last 30 days: $BACKUP_REMOTE/media/removed/<date>/)"
  exit 0
fi

if [[ "${1:-}" == "--list" ]]; then
  [[ -n "$BACKUP_REMOTE" ]] || { echo "BACKUP_REMOTE is not set." >&2; exit 1; }
  rclone lsl "$BACKUP_REMOTE" --max-depth 1 --include 'db-*.sql.gz' --include 'media-*.tar.gz' | sort -k2,3
  exit 0
fi

# A file that is not on this server is downloaded from BACKUP_REMOTE into BACKUP_DIR.
fetch() {
  local file="$1"
  if [[ -z "$file" || -f "$file" ]]; then
    printf '%s' "$file"
    return
  fi
  if [[ -z "$BACKUP_REMOTE" ]]; then
    echo "Not found: $file (and BACKUP_REMOTE is not set)" >&2
    exit 1
  fi
  local name
  name="$(basename "$file")"
  log "Downloading $name from $BACKUP_REMOTE" >&2
  mkdir -p "$BACKUP_DIR"
  rclone copyto "$BACKUP_REMOTE/$name" "$BACKUP_DIR/$name" </dev/null >&2
  printf '%s' "$BACKUP_DIR/$name"
}

db_file="$(fetch "${1:-}")"
media_file="$(fetch "${2:-}")"
if [[ -z "$db_file" || ! -f "$db_file" ]]; then
  echo "Usage: $0 <db-*.sql.gz> [media-*.tar.gz]" >&2
  exit 1
fi
if [[ -n "$media_file" && ! -f "$media_file" ]]; then
  echo "Media archive not found: $media_file" >&2
  exit 1
fi
gzip -t "$db_file"

echo "This REPLACES the live database${media_file:+ and all media} with:"
echo "  $db_file"
[[ -n "$media_file" ]] && echo "  $media_file"
read -r -p "Type RESTORE to continue: " answer
if [[ "$answer" != "RESTORE" ]]; then
  echo "Cancelled."
  exit 1
fi

log "Safety backup of the current state first"
"$(dirname "${BASH_SOURCE[0]}")/backup.sh"

log "Stopping the backend"
compose stop backend

log "Restoring the database"
compose exec -T mysql sh -c \
  'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "DROP DATABASE IF EXISTS \`$MYSQL_DATABASE\`; CREATE DATABASE \`$MYSQL_DATABASE\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; GRANT ALL ON \`$MYSQL_DATABASE\`.* TO \`$MYSQL_USER\`@\`%\`;"'
gunzip -c "$db_file" | compose exec -T mysql sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"'

if [[ -n "$media_file" ]]; then
  log "Restoring media"
  compose run --rm --no-deps -T --entrypoint sh backend -c 'find /app/data/media -mindepth 1 -delete && tar -C /app/data/media -xzf -' < "$media_file"
fi

log "Starting the backend"
compose up -d backend
log "Restore done. Check the site, then: docker compose ... logs backend"
log "Photos in R2: run $0 --r2-media (dry run), then --r2-media --apply"
