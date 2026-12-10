#!/usr/bin/env bash
# Database dump (gzip) + media archive into BACKUP_DIR (kept 14 days), then an off-site copy with
# rclone to BACKUP_REMOTE (kept 30 days; any rclone remote, Cloudflare R2 by default, see deploy.md),
# then the R2 photo bucket (backup-media-bucket.sh).
# Cron (as the deploy user, nightly 02:30 server time):
#   30 2 * * * /home/deploy/propertyhub/infra/scripts/backup.sh >> /var/backups/propertyhub/backup.log 2>&1
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BACKUP_DIR="$(env_value BACKUP_DIR)"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/propertyhub}"
BACKUP_REMOTE="$(env_value BACKUP_REMOTE)"
RETENTION_DAYS=14
REMOTE_RETENTION_DAYS=30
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

log "Archiving media to $media_file"
# Throwaway container on the media volume: works even when the backend container is down.
compose run --rm --no-deps -T --entrypoint tar backend -C /app/data/media -czf - . > "$media_file.part"
mv "$media_file.part" "$media_file"

log "Removing backups older than $RETENTION_DAYS days"
find "$BACKUP_DIR" -maxdepth 1 -type f \( -name 'db-*.sql.gz' -o -name 'media-*.tar.gz' \) -mtime +"$RETENTION_DAYS" -delete
find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.part' -mmin +60 -delete

log "Local backup done: $(du -h "$db_file" | cut -f1) database, $(du -h "$media_file" | cut -f1) media"

if [[ -z "$BACKUP_REMOTE" ]]; then
  log "BACKUP_REMOTE not set: no off-site copy (download the backups yourself, see docs/deploy.md)"
  exit 0
fi
log "Uploading to $BACKUP_REMOTE"
rclone copyto "$db_file" "$BACKUP_REMOTE/$(basename "$db_file")" </dev/null
rclone copyto "$media_file" "$BACKUP_REMOTE/$(basename "$media_file")" </dev/null
log "Removing remote backups older than $REMOTE_RETENTION_DAYS days"
rclone delete "$BACKUP_REMOTE" --max-depth 1 --min-age "${REMOTE_RETENTION_DAYS}d" --include 'db-*.sql.gz' --include 'media-*.tar.gz' </dev/null
log "Off-site copy done"
# Photos in the R2 bucket (MEDIA_STORAGE=r2); the archive above only holds the local volume.
"$(dirname "${BASH_SOURCE[0]}")/backup-media-bucket.sh"
