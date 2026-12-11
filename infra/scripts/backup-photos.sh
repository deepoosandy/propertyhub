#!/usr/bin/env bash
# Incremental off-site photo backup, run by backup.sh after the database dump.
# Source: the server's media volume (MEDIA_STORAGE=local, default) or, with R2 photos,
# MEDIA_BACKUP_SOURCE (read-only token on the bucket). It is mirrored into
# BACKUP_REMOTE/media/current: only new or changed photos are uploaded, so the off-site copy holds
# the photos once. Photos deleted or replaced at the source move to
# BACKUP_REMOTE/media/removed/<UTC stamp>/ and are kept BACKUP_REMOTE_KEEP_DAYS (30), so a deletion
# never destroys the backup at once. Off-site credentials stay in the host's rclone config
# (docs/deploy.md step 14); the backend never sees them.
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BACKUP_REMOTE="$(env_value BACKUP_REMOTE)"
MEDIA_BACKUP_SOURCE="$(env_value MEDIA_BACKUP_SOURCE)"
# An environment value wins (one-off rerun after a deliberate clean-up), else .env.prod, else 200.
MAX_DELETE="${MEDIA_BACKUP_MAX_DELETE:-$(env_value MEDIA_BACKUP_MAX_DELETE)}"
MAX_DELETE="${MAX_DELETE:-200}"
[[ "$MAX_DELETE" =~ ^[0-9]+$ ]] || { echo "MEDIA_BACKUP_MAX_DELETE must be a number" >&2; exit 1; }
KEEP_DAYS="$(env_value BACKUP_REMOTE_KEEP_DAYS)"
KEEP_DAYS="${KEEP_DAYS:-30}"
[[ "$KEEP_DAYS" =~ ^[0-9]+$ ]] || { echo "BACKUP_REMOTE_KEEP_DAYS must be a number" >&2; exit 1; }

if [[ -z "$BACKUP_REMOTE" ]]; then
  log "BACKUP_REMOTE not set: photos not backed up off-site"
  exit 0
fi

if [[ -n "$MEDIA_BACKUP_SOURCE" ]]; then
  # R2 bucket: host rclone with both remotes from the host config.
  source_path="$MEDIA_BACKUP_SOURCE"
  photo_rclone() { backup_rclone "$@"; }
elif [[ "$(env_value MEDIA_STORAGE)" == r2 ]]; then
  echo "MEDIA_STORAGE=r2 but MEDIA_BACKUP_SOURCE is empty: R2 photos are NOT backed up." >&2
  exit 1
else
  # Media volume: rclone in a container that sees the volume read-only and the deploy user's
  # rclone config (running as the deploy user, so a refreshed Drive token is saved back as theirs).
  source_path=/media
  volume="$(media_volume)"
  rclone_conf_dir="$(dirname "$(rclone config file | tail -n 1)")"
  photo_rclone() {
    local flags=()
    read -r -a flags <<<"${BACKUP_RCLONE_FLAGS-$(env_value BACKUP_RCLONE_FLAGS)}"
    docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -e XDG_CACHE_HOME=/tmp \
      -v "$volume:/media:ro" -v "$rclone_conf_dir:/config/rclone" \
      "$RCLONE_IMAGE" "${flags[@]}" "$@"
  }
fi

current="$BACKUP_REMOTE/media/current"
removed="$BACKUP_REMOTE/media/removed"
stamp="$(date -u '+%Y%m%dT%H%M%SZ')"
# Unfinished uploads of the backend (LocalFileStorage temp files) are never backed up.
filters=(--exclude '.upload-*.tmp')

# An empty listing (wrong bucket, token without list permission, volume not mounted) must not
# empty the backup.
# stderr is dropped: `head` closing the pipe makes rclone log a harmless "broken pipe".
if [[ -z "$(photo_rclone lsf -R --files-only --max-depth 4 "${filters[@]}" "$source_path" </dev/null 2>/dev/null | head -n 1)" ]] \
  && [[ -n "$(photo_rclone lsf -R --files-only "$current" </dev/null 2>/dev/null | head -n 1)" ]]; then
  echo "Photo source $source_path lists no files but the backup has some: not syncing." >&2
  exit 1
fi

log "Mirroring photos from $source_path to $current (removed files to $removed/$stamp)"
# Mass removals need a person: rclone stops after MEDIA_BACKUP_MAX_DELETE removals (default 200) and
# exits non-zero (up to that many photos may already be in removed/<stamp>, still recoverable), so a wiped or vandalised photo store cannot push the whole mirror into removed/.
# After a deliberate large clean-up, rerun once with MEDIA_BACKUP_MAX_DELETE set higher.
if ! photo_rclone sync "$source_path" "$current" "${filters[@]}" --backup-dir "$removed/$stamp" \
    --max-delete "$MAX_DELETE" --stats-one-line </dev/null; then
  echo "Photo mirror stopped: more than $MAX_DELETE photos would be removed, or rclone failed." >&2
  echo "Check the photos. If the removals are intended, rerun with MEDIA_BACKUP_MAX_DELETE=<higher>." >&2
  exit 1
fi

cutoff="$(date -u -d "-$KEEP_DAYS days" '+%Y%m%dT%H%M%SZ')"
log "Purging removed photos older than $KEEP_DAYS days"
while IFS= read -r dir; do
  dir="${dir%/}"
  if [[ "$dir" =~ ^[0-9]{8}T[0-9]{6}Z$ && "$dir" < "$cutoff" ]]; then
    photo_rclone purge "$removed/$dir" </dev/null
  fi
done < <(photo_rclone lsf --dirs-only "$removed" </dev/null 2>/dev/null || true)
log "Photo backup done"
