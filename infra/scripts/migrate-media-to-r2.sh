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

account_id="$(env_value R2_ACCOUNT_ID)"
bucket="$(env_value R2_MEDIA_BUCKET)"
for name in R2_ACCOUNT_ID R2_ACCESS_KEY_ID R2_SECRET_ACCESS_KEY R2_MEDIA_BUCKET; do
  if [[ -z "$(env_value "$name")" ]]; then
    echo "Set $name in $ENV_FILE first." >&2
    exit 1
  fi
done

# rclone remote "dst" from env vars; the secrets go through the environment, never argv.
RCLONE_CONFIG_DST_TYPE=s3
RCLONE_CONFIG_DST_PROVIDER=Cloudflare
RCLONE_CONFIG_DST_ENDPOINT="https://$account_id.r2.cloudflarestorage.com"
RCLONE_CONFIG_DST_ACCESS_KEY_ID="$(env_value R2_ACCESS_KEY_ID)"
RCLONE_CONFIG_DST_SECRET_ACCESS_KEY="$(env_value R2_SECRET_ACCESS_KEY)"
RCLONE_CONFIG_DST_NO_CHECK_BUCKET=true
export RCLONE_CONFIG_DST_TYPE RCLONE_CONFIG_DST_PROVIDER RCLONE_CONFIG_DST_ENDPOINT \
  RCLONE_CONFIG_DST_ACCESS_KEY_ID RCLONE_CONFIG_DST_SECRET_ACCESS_KEY RCLONE_CONFIG_DST_NO_CHECK_BUCKET

rclone() {
  docker run --rm \
    -v propertyhub_media:/media:ro \
    -e RCLONE_CONFIG_DST_TYPE -e RCLONE_CONFIG_DST_PROVIDER -e RCLONE_CONFIG_DST_ENDPOINT \
    -e RCLONE_CONFIG_DST_ACCESS_KEY_ID -e RCLONE_CONFIG_DST_SECRET_ACCESS_KEY \
    -e RCLONE_CONFIG_DST_NO_CHECK_BUCKET \
    "$RCLONE_IMAGE" "$@"
}

# Same headers as the backend's uploads (R2Storage); temp files of interrupted uploads are skipped.
copy_args=(copy /media "dst:$bucket" --checksum --exclude '.upload-*.tmp'
  --header-upload 'Cache-Control: public, max-age=31536000, immutable' --stats-one-line -v)

if [[ "$apply" == false ]]; then
  log "Dry run: files that would be copied to $bucket (nothing is changed)"
  rclone "${copy_args[@]}" --dry-run
  log "Dry run done. Run again with --apply to copy."
  exit 0
fi

log "Copying the media volume to $bucket"
rclone "${copy_args[@]}"
log "Verifying: every local file must exist in the bucket with the same checksum"
rclone check /media "dst:$bucket" --one-way --exclude '.upload-*.tmp'
log "Media migration OK"
