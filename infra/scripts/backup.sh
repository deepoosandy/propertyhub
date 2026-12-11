#!/usr/bin/env bash
# Nightly backup (docs/deploy.md step 14):
#  - database dump db-<stamp>.sql.gz into BACKUP_DIR (kept BACKUP_KEEP_DAYS, 14) and off-site to
#    BACKUP_REMOTE (kept BACKUP_REMOTE_KEEP_DAYS, 30; encrypted Google Drive remote gdrive-crypt:);
#  - photo archive media-<stamp>.tar.gz on the server only (kept BACKUP_MEDIA_KEEP_DAYS, 2: quick
#    local rollback; MEDIA_STORAGE=local only);
#  - photos off-site incrementally (backup-photos.sh: BACKUP_REMOTE/media/current, photos stored once).
# Exits 3 (after finishing) when a disk is fuller than DISK_WARN_PERCENT (default 80).
# Cron (as the deploy user, nightly 02:30 server time):
#   30 2 * * * /home/deploy/propertyhub/infra/scripts/backup.sh >> /var/backups/propertyhub/backup.log 2>&1
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BACKUP_DIR="$(env_value BACKUP_DIR)"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/propertyhub}"
BACKUP_REMOTE="$(env_value BACKUP_REMOTE)"
# Days kept locally / off-site for the dumps; local photo archives (full copies) only a few days.
RETENTION_DAYS="$(env_value BACKUP_KEEP_DAYS)"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
REMOTE_RETENTION_DAYS="$(env_value BACKUP_REMOTE_KEEP_DAYS)"
REMOTE_RETENTION_DAYS="${REMOTE_RETENTION_DAYS:-30}"
[[ "$RETENTION_DAYS" =~ ^[0-9]+$ && "$REMOTE_RETENTION_DAYS" =~ ^[0-9]+$ ]] \
  || { echo "BACKUP_KEEP_DAYS and BACKUP_REMOTE_KEEP_DAYS must be numbers" >&2; exit 1; }
MEDIA_KEEP_DAYS="$(env_value BACKUP_MEDIA_KEEP_DAYS)"
MEDIA_KEEP_DAYS="${MEDIA_KEEP_DAYS:-2}"
[[ "$MEDIA_KEEP_DAYS" =~ ^[0-9]+$ ]] || { echo "BACKUP_MEDIA_KEEP_DAYS must be a number" >&2; exit 1; }
DISK_WARN_PERCENT="${DISK_WARN_PERCENT:-$(env_value DISK_WARN_PERCENT)}"
DISK_WARN_PERCENT="${DISK_WARN_PERCENT:-80}"
[[ "$DISK_WARN_PERCENT" =~ ^[0-9]+$ ]] || { echo "DISK_WARN_PERCENT must be a number" >&2; exit 1; }
stamp="$(date -u '+%Y%m%dT%H%M%SZ')"
mkdir -p "$BACKUP_DIR"
umask 077

db_file="$BACKUP_DIR/db-$stamp.sql.gz"
media_file="$BACKUP_DIR/media-$stamp.tar.gz"
# Half-written files never stay behind (failed dump, full disk, Ctrl+C).
trap 'rm -f "$db_file.part" "$media_file.part"' EXIT

log "Dumping database to $db_file"
# Password comes from the container's own env, never from this script's command line.
compose exec -T mysql sh -c \
  'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --quick --routines --triggers --no-tablespaces --set-gtid-purged=OFF "$MYSQL_DATABASE"' \
  | gzip -9 > "$db_file.part"
mv "$db_file.part" "$db_file"

if [[ "$(env_value MEDIA_STORAGE)" != r2 ]]; then
  log "Archiving photos to $media_file (server only)"
  # Throwaway container on the media volume: works even when the backend container is down.
  compose run --rm --no-deps -T --entrypoint tar backend -C /app/data/media -czf - . > "$media_file.part"
  mv "$media_file.part" "$media_file"
fi

log "Removing backups older than $RETENTION_DAYS days"
find "$BACKUP_DIR" -maxdepth 1 -type f -name 'db-*.sql.gz' -mtime +"$RETENTION_DAYS" -delete
find "$BACKUP_DIR" -maxdepth 1 -type f -name 'media-*.tar.gz' -mtime +"$MEDIA_KEEP_DAYS" -delete
find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.part' -mmin +60 -delete

summary="$(du -h "$db_file" | cut -f1) database"
[[ -f "$media_file" ]] && summary+=", $(du -h "$media_file" | cut -f1) photo archive"
log "Local backup done: $summary"

# Disk check at the end (also when there is no off-site copy): warn, never stop the backup.
check_disks() {
  local dirs=("$BACKUP_DIR") dir used warned=0
  dirs+=("$(docker info --format '{{.DockerRootDir}}' 2>/dev/null || true)")
  for dir in "${dirs[@]}"; do
    [[ -n "$dir" && -d "$dir" ]] || continue
    used="$(df -P "$dir" 2>/dev/null | awk 'NR == 2 { sub("%", "", $5); print $5 }' || true)"
    [[ "$used" =~ ^[0-9]+$ ]] || { log "Disk use of $dir unknown: not checked"; continue; }
    if (( used > DISK_WARN_PERCENT )); then
      log "WARNING: disk of $dir is ${used}% full (limit ${DISK_WARN_PERCENT}%): free space (docs/deploy.md, Disk space)"
      warned=1
    fi
  done
  if (( warned )); then
    log "DISK_WARNING=1"
    exit "$BACKUP_DISK_WARNING"
  fi
}

if [[ -z "$BACKUP_REMOTE" ]]; then
  log "BACKUP_REMOTE not set: no off-site copy (download the backups yourself, see docs/deploy.md)"
  check_disks
  exit 0
fi
log "Uploading to $BACKUP_REMOTE"
backup_rclone copyto "$db_file" "$BACKUP_REMOTE/$(basename "$db_file")" </dev/null
log "Removing remote dumps older than $REMOTE_RETENTION_DAYS days"
# media-*.tar.gz: full archives uploaded by older versions of this script.
backup_rclone delete "$BACKUP_REMOTE" --max-depth 1 --min-age "${REMOTE_RETENTION_DAYS}d" --include 'db-*.sql.gz' --include 'media-*.tar.gz' </dev/null
log "Off-site copy done"
if [[ "${PHOTO_BACKUP:-}" == skip ]]; then
  log "Off-site photo mirror skipped (PHOTO_BACKUP=skip)"
else
  "$(dirname "${BASH_SOURCE[0]}")/backup-photos.sh"
fi
check_disks
