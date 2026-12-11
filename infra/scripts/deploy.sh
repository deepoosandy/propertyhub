#!/usr/bin/env bash
# Update the API server to the latest code on the current branch (run on the server as the deploy user):
#   infra/scripts/deploy.sh            # git pull, build, backup, restart, health check, smoke test
#   infra/scripts/deploy.sh --no-pull  # deploy the code as it is checked out now
# Images are built BEFORE anything is stopped, so a failed build leaves the running API untouched.
# The website is deployed separately by Cloudflare Pages on every push (docs/deploy.md).
# shellcheck source=infra/scripts/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
cd "$REPO_DIR"

api_domain="$(env_value API_DOMAIN)"
previous_commit="$(git rev-parse --short HEAD)"

if [[ "${1:-}" != "--no-pull" ]]; then
  log "Pulling latest code"
  git pull --ff-only
fi
commit="$(git rev-parse --short HEAD)"
log "Deploying $commit (was $previous_commit)"

log "Building images (the running containers keep serving)"
compose build --pull
compose pull --quiet mysql nginx

# Nginx renders its templates only at container start, so changed config (also from a local edit
# with --no-pull) needs a new container. Test the new config first; a broken one stops the deploy
# while the running Nginx keeps serving.
nginx_state="$REPO_DIR/infra/data/nginx-config.sha256"
nginx_hash="$(find "$REPO_DIR/infra/nginx" -type f -print0 | sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)"
nginx_changed=false
if [[ "$(cat "$nginx_state" 2>/dev/null || true)" != "$nginx_hash" ]]; then
  nginx_changed=true
  log "Nginx config changed: testing it"
  compose run --rm --no-deps -T nginx nginx -t
fi

if grep -qx mysql <<<"$(compose ps --status running --services 2>/dev/null)"; then
  log "Backup before deploy"
  # A disk warning (exit 3) is logged by backup.sh and does not block the deploy.
  "$REPO_DIR/infra/scripts/backup.sh" || [[ $? -eq $BACKUP_DISK_WARNING ]]
else
  log "MySQL not running yet (first deploy): skipping the backup"
fi

log "Starting the new containers"
compose up -d --remove-orphans
if [[ "$nginx_changed" == true ]]; then
  compose up -d --no-deps --force-recreate nginx
  mkdir -p "$(dirname "$nginx_state")"
  printf '%s\n' "$nginx_hash" > "$nginx_state"
fi

# Keep the Cloudflare-only firewall (server-setup.sh --cloudflare-only) in step with the repo.
cf_list="$REPO_DIR/infra/scripts/cloudflare-ips.txt"
if [[ -f /etc/propertyhub-cloudflare-ips.txt ]] && ! cmp -s "$cf_list" /etc/propertyhub-cloudflare-ips.txt; then
  log "Cloudflare IP list changed: updating the firewall"
  sudo install -m 644 "$cf_list" /etc/propertyhub-cloudflare-ips.txt
  sudo systemctl restart propertyhub-cloudflare-firewall.service
fi

log "Waiting for the backend to become healthy (Flyway migrations run on start)"
backend_id="$(compose ps -q backend)"
status="starting"
for _ in $(seq 1 60); do
  status="$(docker inspect -f '{{.State.Health.Status}}' "$backend_id" 2>/dev/null || echo unknown)"
  [[ "$status" == "healthy" || "$status" == "unhealthy" ]] && break
  sleep 5
done

smoke_ok=true
if [[ "$status" != "healthy" ]]; then
  smoke_ok=false
  log "Backend is $status. Last log lines:"
  compose logs --tail 60 backend || true
else
  log "Smoke test through Nginx on this server"
  # Nginx's container-local HTTP listener runs the same API config without the client
  # certificate that Authenticated Origin Pulls require from outside.
  if ! compose exec -T nginx wget -q -O /dev/null --header "Host: $api_domain" \
    "http://127.0.0.1:8080/api/v1/cities"; then
    smoke_ok=false
    log "API smoke test failed"
    compose logs --tail 30 nginx || true
  fi
  # From outside, without Cloudflare's client certificate, the origin must refuse (HTTP 400).
  aop_code="$(curl -sk -o /dev/null -w '%{http_code}' --max-time 10 \
    --resolve "$api_domain:443:127.0.0.1" "https://$api_domain/api/v1/cities" || true)"
  if [[ "$aop_code" != "400" ]]; then
    smoke_ok=false
    log "Origin answered $aop_code without Cloudflare's client certificate (expected 400)"
  fi
fi

if [[ "$smoke_ok" == true ]]; then
  log "Deploy of $commit OK: https://$api_domain"
  docker image prune -f >/dev/null
  exit 0
fi

cat >&2 <<MSG

DEPLOY FAILED for $commit. The database was backed up before the deploy (BACKUP_DIR).
Roll back to the previous code ($previous_commit):
  cd $REPO_DIR
  git checkout $previous_commit
  infra/scripts/deploy.sh --no-pull
If a database migration ran and broke data, restore the backup made just now:
  infra/scripts/restore.sh <BACKUP_DIR>/db-<newest>.sql.gz
Then return to the branch with: git checkout main
MSG
exit 1
