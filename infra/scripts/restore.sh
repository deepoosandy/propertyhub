#!/usr/bin/env bash
# Restore a backup made by backup.sh. Replaces ALL current data.
#   infra/scripts/restore.sh /var/backups/propertyhub/db-20270101T023000Z.sql.gz [/var/backups/propertyhub/media-20270101T023000Z.tar.gz]
#   infra/scripts/restore.sh --list                                        # backups in BACKUP_REMOTE
#   infra/scripts/restore.sh db-20270101T023000Z.sql.gz [media-...tar.gz]  # dump not on disk: fetched from BACKUP_REMOTE
#   infra/scripts/restore.sh db-....sql.gz --photos [--removed <stamp>]      # + photos from BACKUP_REMOTE/media/current
#                                                                          #   (+ photos deleted at <stamp>)
#   infra/scripts/restore.sh --r2-media [--apply]                           # photos back into the R2 bucket
# media-*.tar.gz = local photo archive (last BACKUP_MEDIA_KEEP_DAYS nights); --photos = the off-site
# mirror. With R2 photos (later, optional) restore the database alone and run --r2-media.
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

# Downloaded dumps and photos hold personal data: owner-only (the photo folder is opened up just
# enough for the backend container that copies it into the volume).
umask 077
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
    backup_rclone "${args[@]}" --dry-run </dev/null
    log "Run again with --r2-media --apply to copy."
    exit 0
  fi
  log "Copying photos from $BACKUP_REMOTE/media/current to $MEDIA_BUCKET"
  backup_rclone "${args[@]}" </dev/null
  keep_days="$(env_value BACKUP_REMOTE_KEEP_DAYS)"
  log "Photo restore done (deleted photos of the last ${keep_days:-30} days: $BACKUP_REMOTE/media/removed/<date>/)"
  exit 0
fi

if [[ "${1:-}" == "--list" ]]; then
  [[ -n "$BACKUP_REMOTE" ]] || { echo "BACKUP_REMOTE is not set." >&2; exit 1; }
  backup_rclone lsl "$BACKUP_REMOTE" --max-depth 1 --include 'db-*.sql.gz' --include 'media-*.tar.gz' | sort -k2,3
  echo "Photos: $BACKUP_REMOTE/media/current; deleted photos by date (use with --photos --removed <stamp>):"
  backup_rclone lsf --dirs-only "$BACKUP_REMOTE/media/removed" 2>/dev/null | sed 's#/$##; s#^#  #' || true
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
  backup_rclone copyto "$BACKUP_REMOTE/$name" "$BACKUP_DIR/$name" </dev/null >&2
  printf '%s' "$BACKUP_DIR/$name"
}

usage() {
  echo "Usage: $0 <db-*.sql.gz> [media-*.tar.gz | --photos [--removed <stamp>]]" >&2
  exit 1
}
db_file="$(fetch "${1:-}")"
[[ -n "$db_file" && -f "$db_file" ]] || usage
shift
media_file=""
photos=false
removed_stamp=""
case "${1:-}" in
  "") ;;
  --photos)
    photos=true
    if [[ "${2:-}" == --removed ]]; then
      [[ "${3:-}" =~ ^[0-9]{8}T[0-9]{6}Z$ ]] || usage
      removed_stamp="$3"
    elif [[ -n "${2:-}" ]]; then
      usage
    fi
    ;;
  *)
    media_file="$(fetch "$1")"
    [[ -f "$media_file" ]] || { echo "Photo archive not found: $media_file" >&2; exit 1; }
    ;;
esac
if [[ "$photos" == true ]]; then
  [[ -n "$BACKUP_REMOTE" ]] || { echo "BACKUP_REMOTE is not set." >&2; exit 1; }
  if [[ "$(env_value MEDIA_STORAGE)" == r2 ]]; then
    echo "Photos are in R2: restore the database alone, then use $0 --r2-media." >&2
    exit 1
  fi
fi
gzip -t "$db_file"

echo "This REPLACES the live database with:"
echo "  $db_file"
[[ -n "$media_file" ]] && echo "and ALL photos with the archive $media_file"
[[ "$photos" == true ]] && echo "and ALL photos with $BACKUP_REMOTE/media/current${removed_stamp:+ + media/removed/$removed_stamp (deleted photos)}"
read -r -p "Type RESTORE to continue: " answer
if [[ "$answer" != "RESTORE" ]]; then
  echo "Cancelled."
  exit 1
fi

log "Safety backup of the current state first"
# A disk warning (exit 3) must not block a restore. No off-site photo mirror here: it would
# overwrite media/current, the copy being restored (the safety backup keeps a local photo archive).
PHOTO_BACKUP=skip "$(dirname "${BASH_SOURCE[0]}")/backup.sh" || [[ $? -eq $BACKUP_DISK_WARNING ]]

photo_dir=""
if [[ "$photos" == true ]]; then
  photo_dir="$BACKUP_DIR/photos-restore-$(date -u '+%Y%m%dT%H%M%SZ')"
  trap 'rm -rf "$photo_dir"' EXIT
  if [[ -n "$removed_stamp" ]]; then
    log "Downloading deleted photos of $removed_stamp"
    backup_rclone copy "$BACKUP_REMOTE/media/removed/$removed_stamp" "$photo_dir" </dev/null
  fi
  log "Downloading photos from $BACKUP_REMOTE/media/current"
  backup_rclone copy "$BACKUP_REMOTE/media/current" "$photo_dir" </dev/null
  # Readable by the backend container user that copies them into the volume (parent stays private).
  chmod -R a+rX "$photo_dir"
fi

log "Stopping the backend"
compose stop backend

log "Restoring the database"
compose exec -T mysql sh -c \
  'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "DROP DATABASE IF EXISTS \`$MYSQL_DATABASE\`; CREATE DATABASE \`$MYSQL_DATABASE\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; GRANT ALL ON \`$MYSQL_DATABASE\`.* TO \`$MYSQL_USER\`@\`%\`;"'
gunzip -c "$db_file" | compose exec -T mysql sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"'

if [[ -n "$photo_dir" ]]; then
  log "Restoring photos"
  compose run --rm --no-deps -T -v "$photo_dir:/restore:ro" --entrypoint sh backend \
    -c 'find /app/data/media -mindepth 1 -delete && cp -R /restore/. /app/data/media/'
fi
if [[ -n "$media_file" ]]; then
  log "Restoring photos from the archive"
  compose run --rm --no-deps -T --entrypoint sh backend -c 'find /app/data/media -mindepth 1 -delete && tar -C /app/data/media -xzf -' < "$media_file"
fi

log "Starting the backend"
compose up -d backend
log "Restore done. Check the site, then: docker compose ... logs backend"
if [[ "$(env_value MEDIA_STORAGE)" == r2 ]]; then
  log "Photos in R2: run $0 --r2-media (dry run), then --r2-media --apply"
fi
