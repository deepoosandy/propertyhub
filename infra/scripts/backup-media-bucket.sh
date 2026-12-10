#!/usr/bin/env bash
# Off-site copy of the R2 photo bucket (MEDIA_STORAGE=r2), run by backup.sh after the database.
# MEDIA_BACKUP_SOURCE (read-only token on the media bucket) is mirrored into
# BACKUP_REMOTE/media/current (token on the backup bucket only). Photos deleted or replaced in the
# media bucket are moved to BACKUP_REMOTE/media/removed/<UTC stamp>/ and kept 30 days, so a
# deletion never destroys the backup at once. Both remotes are host rclone remotes
# (~/.config/rclone/rclone.conf, docs/deploy.md step 14); the backend never sees these tokens.
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BACKUP_REMOTE="$(env_value BACKUP_REMOTE)"
MEDIA_BACKUP_SOURCE="$(env_value MEDIA_BACKUP_SOURCE)"
# An environment value wins (one-off rerun after a deliberate clean-up), else .env.prod, else 200.
MAX_DELETE="${MEDIA_BACKUP_MAX_DELETE:-$(env_value MEDIA_BACKUP_MAX_DELETE)}"
MAX_DELETE="${MAX_DELETE:-200}"
[[ "$MAX_DELETE" =~ ^[0-9]+$ ]] || { echo "MEDIA_BACKUP_MAX_DELETE must be a number" >&2; exit 1; }
REMOVED_RETENTION_DAYS=30

if [[ -z "$BACKUP_REMOTE" || -z "$MEDIA_BACKUP_SOURCE" ]]; then
  log "BACKUP_REMOTE or MEDIA_BACKUP_SOURCE not set: R2 photo bucket not backed up"
  exit 0
fi

current="$BACKUP_REMOTE/media/current"
removed="$BACKUP_REMOTE/media/removed"
stamp="$(date -u '+%Y%m%dT%H%M%SZ')"

# An empty listing (wrong bucket name, token without list permission) must not empty the backup.
if [[ -z "$(rclone lsf -R --files-only --max-depth 4 "$MEDIA_BACKUP_SOURCE" </dev/null | head -n 1)" ]] \
  && [[ -n "$(rclone lsf -R --files-only "$current" </dev/null 2>/dev/null | head -n 1)" ]]; then
  echo "MEDIA_BACKUP_SOURCE $MEDIA_BACKUP_SOURCE lists no files but the backup has some: not syncing." >&2
  exit 1
fi

log "Mirroring $MEDIA_BACKUP_SOURCE to $current (removed files to $removed/$stamp)"
# Mass removals need a person: rclone stops after MEDIA_BACKUP_MAX_DELETE removals (default 200) and
# exits non-zero, so a wiped or vandalised media bucket cannot push the whole mirror into removed/.
# After a deliberate large clean-up, rerun once with MEDIA_BACKUP_MAX_DELETE set higher.
if ! rclone sync "$MEDIA_BACKUP_SOURCE" "$current" --backup-dir "$removed/$stamp" \
    --max-delete "$MAX_DELETE" --stats-one-line </dev/null; then
  echo "Photo mirror stopped: more than $MAX_DELETE photos would be removed, or rclone failed." >&2
  echo "Check the media bucket. If the removals are intended, rerun with MEDIA_BACKUP_MAX_DELETE=<higher>." >&2
  exit 1
fi

cutoff="$(date -u -d "-$REMOVED_RETENTION_DAYS days" '+%Y%m%dT%H%M%SZ')"
log "Purging removed photos older than $REMOVED_RETENTION_DAYS days"
while IFS= read -r dir; do
  dir="${dir%/}"
  if [[ "$dir" =~ ^[0-9]{8}T[0-9]{6}Z$ && "$dir" < "$cutoff" ]]; then
    rclone purge "$removed/$dir" </dev/null
  fi
done < <(rclone lsf --dirs-only "$removed" </dev/null 2>/dev/null || true)
log "Photo bucket backup done"
