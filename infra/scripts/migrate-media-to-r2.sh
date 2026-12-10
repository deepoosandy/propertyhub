#!/usr/bin/env bash
# One-off: copy the photos from the media volume (MEDIA_STORAGE=local) into the R2 media bucket
# (docs/deploy.md step 7a). The database stores relative keys (e.g. 2026/12/<id>/card.jpg), so
# no database change is needed: switching MEDIA_STORAGE/MEDIA_PUBLIC_BASE_URL changes every URL.
# Idempotent (files already in the bucket with the same checksum are skipped); never deletes.
#   infra/scripts/migrate-media-to-r2.sh           # dry run: shows what would be copied
#   infra/scripts/migrate-media-to-r2.sh --apply   # copy, then verify every file is in the bucket
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

RCLONE_IMAGE="rclone/rclone:1.76.1"
case "${1:-}" in
  "") apply=false ;;
  --apply) apply=true ;;
  *) echo "Usage: $0 [--apply]" >&2; exit 2 ;;
esac

export_media_remote

rclone() {
  local env_args=() name
  for name in "${MEDIA_REMOTE_VARS[@]}"; do env_args+=(-e "$name"); done
  docker run --rm -v propertyhub_media:/media:ro "${env_args[@]}" "$RCLONE_IMAGE" "$@"
}

# Temp files of interrupted uploads are skipped.
copy_args=(copy /media "media:$MEDIA_BUCKET" --checksum --exclude '.upload-*.tmp'
  --header-upload "$MEDIA_CACHE_CONTROL" --stats-one-line -v)

if [[ "$apply" == false ]]; then
  log "Dry run: files that would be copied to $MEDIA_BUCKET (nothing is changed)"
  rclone "${copy_args[@]}" --dry-run
  log "Dry run done. Run again with --apply to copy."
  exit 0
fi

log "Copying the media volume to $MEDIA_BUCKET"
rclone "${copy_args[@]}"
log "Verifying: every local file must exist in the bucket with the same checksum"
rclone check /media "media:$MEDIA_BUCKET" --one-way --exclude '.upload-*.tmp'
log "Media migration OK"
