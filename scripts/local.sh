#!/usr/bin/env bash
# Run PropertyHub4U on this computer: database (Docker), backend API, website.
#
#   scripts/local.sh start     # database + backend + website (default)
#   scripts/local.sh demo      # website only, fake data, no backend/database
#   scripts/local.sh stop      # stop website, backend and database (data is kept)
#   scripts/local.sh restart
#   scripts/local.sh status
#   scripts/local.sh logs [backend|web]   # follow a log (Ctrl+C to leave)
#
# Needs: Docker (Docker Desktop or Colima), Java 25 via ~/.m2/toolchains.xml, Node 22+,
# and infra/.env (see docs/run-locally.md). Secrets are read from infra/.env, never printed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="$ROOT/.local"
LOG_DIR="$RUN_DIR/logs"
ENV_FILE="$ROOT/infra/.env"
COMPOSE_FILE="$ROOT/infra/docker-compose.local.yml"
DB_CONTAINER="propertyhub-local-mysql-1"
API_PORT=8080
WEB_PORT=5173

say()  { printf '\033[1;34m==>\033[0m %s\n' "$*"; }
ok()   { printf '\033[1;32m ok\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m !!\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31mERR\033[0m %s\n' "$*" >&2; exit 1; }

port_pids() { lsof -ti "tcp:$1" -sTCP:LISTEN 2>/dev/null || true; }
port_busy() { [ -n "$(port_pids "$1")" ]; }

use_docker() {
  command -v docker >/dev/null || die "Docker is not installed (docs/run-locally.md step 1)."
  if [ -z "${DOCKER_HOST:-}" ] && command -v colima >/dev/null; then
    if ! colima status >/dev/null 2>&1; then
      say "Starting Colima (Docker)…"
      colima start >/dev/null
    fi
    export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
  fi
  docker info >/dev/null 2>&1 || die "Docker is not running. Start Docker Desktop, or run: colima start"
}

load_env() {
  [ -f "$ENV_FILE" ] || die "Missing infra/.env. Create it: cp infra/.env.example infra/.env, then fill it in (docs/run-locally.md step 3)."
  set -a
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  set +a
}

start_db() {
  use_docker
  if docker container inspect "$DB_CONTAINER" >/dev/null 2>&1; then
    docker start "$DB_CONTAINER" >/dev/null
  else
    say "Creating the local MySQL database…"
    docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" up -d \
      || die "Could not create the database. Check MYSQL_USER, MYSQL_PASSWORD, MYSQL_ROOT_PASSWORD in infra/.env."
  fi
  say "Waiting for the database…"
  local state=""
  for _ in $(seq 1 60); do
    state="$(docker inspect -f '{{.State.Health.Status}}' "$DB_CONTAINER" 2>/dev/null || true)"
    [ "$state" = healthy ] && { ok "Database ready (localhost:${MYSQL_PORT:-3306})"; return; }
    sleep 2
  done
  die "Database did not become healthy (state: ${state:-unknown}). See: docker logs $DB_CONTAINER"
}

start_backend() {
  if port_busy "$API_PORT"; then ok "Backend already running on :$API_PORT"; return; fi
  say "Starting the backend API (first run downloads dependencies, can take minutes)…"
  ( cd "$ROOT/backend" && nohup ./mvnw -q spring-boot:run -Dspring-boot.run.profiles=local \
      >"$LOG_DIR/backend.log" 2>&1 & )
  for _ in $(seq 1 120); do
    if curl -fs "http://localhost:$API_PORT/actuator/health" 2>/dev/null | grep -q '"UP"'; then
      ok "Backend ready  http://localhost:$API_PORT"; return
    fi
    if grep -q "APPLICATION FAILED TO START\|BUILD FAILURE" "$LOG_DIR/backend.log" 2>/dev/null; then
      tail -25 "$LOG_DIR/backend.log" >&2
      die "Backend failed to start (full log: .local/logs/backend.log)"
    fi
    sleep 3
  done
  die "Backend not ready after 6 minutes (log: .local/logs/backend.log)"
}

start_web() {
  local mode="$1"   # real | demo
  if port_busy "$WEB_PORT"; then ok "Website already running on :$WEB_PORT"; return; fi
  command -v npm >/dev/null || die "Node.js is not installed (docs/run-locally.md step 1)."
  if [ ! -d "$ROOT/frontend/node_modules" ]; then
    say "Installing website dependencies (first time)…"
    (cd "$ROOT/frontend" && npm ci --silent)
  fi
  say "Starting the website ($mode mode)…"
  local mocks=false; [ "$mode" = demo ] && mocks=true
  ( cd "$ROOT/frontend" && VITE_USE_MOCKS="$mocks" nohup npm run dev >"$LOG_DIR/web.log" 2>&1 & )
  for _ in $(seq 1 40); do
    if curl -fs -o /dev/null "http://localhost:$WEB_PORT/"; then ok "Website ready  http://localhost:$WEB_PORT"; return; fi
    sleep 1
  done
  die "Website did not start (log: .local/logs/web.log)"
}

stop_port() {
  local name="$1" port="$2" pids
  pids="$(port_pids "$port")"
  if [ -z "$pids" ]; then ok "$name not running"; return; fi
  # shellcheck disable=SC2086
  kill $pids 2>/dev/null || true
  for _ in $(seq 1 15); do port_busy "$port" || { ok "$name stopped"; return; }; sleep 1; done
  # shellcheck disable=SC2086
  kill -9 $(port_pids "$port") 2>/dev/null || true
  ok "$name stopped (forced)"
}

cmd_start() {
  mkdir -p "$LOG_DIR"
  load_env
  start_db
  start_backend
  start_web real
  echo
  ok "PropertyHub4U is running: open http://localhost:$WEB_PORT"
  echo "    Log in with any 10-digit mobile number and the OTP_DEV_CODE from infra/.env."
  echo "    The number in ADMIN_PHONES is the admin. Payments use the local 'Test payment' panel."
  echo "    Logs: scripts/local.sh logs backend|web     Stop: scripts/local.sh stop"
}

cmd_demo() {
  mkdir -p "$LOG_DIR"
  if port_busy "$WEB_PORT"; then die "Port $WEB_PORT is in use; run scripts/local.sh stop first."; fi
  start_web demo
  echo
  ok "Demo mode (fake data, nothing saved): http://localhost:$WEB_PORT"
  echo "    OTP 123456 for all. 9999900000 admin, 9999900001 moderator, 9999900002 verified broker,"
  echo "    9876543210 owner with sample listings, any other number = new user."
}

cmd_stop() {
  stop_port "Website" "$WEB_PORT"
  stop_port "Backend" "$API_PORT"
  if command -v docker >/dev/null; then
    [ -z "${DOCKER_HOST:-}" ] && [ -S "$HOME/.colima/default/docker.sock" ] && export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
    if docker container inspect "$DB_CONTAINER" >/dev/null 2>&1; then
      docker stop "$DB_CONTAINER" >/dev/null && ok "Database stopped (data kept)"
    fi
  fi
}

cmd_status() {
  if port_busy "$WEB_PORT"; then ok "Website  http://localhost:$WEB_PORT"; else warn "Website  stopped"; fi
  if curl -fs "http://localhost:$API_PORT/actuator/health" 2>/dev/null | grep -q '"UP"'; then
    ok "Backend  http://localhost:$API_PORT (healthy)"
  elif port_busy "$API_PORT"; then warn "Backend  starting or unhealthy (scripts/local.sh logs backend)"
  else warn "Backend  stopped"; fi
  [ -z "${DOCKER_HOST:-}" ] && [ -S "$HOME/.colima/default/docker.sock" ] && export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
  local db; db="$(docker inspect -f '{{.State.Status}} {{.State.Health.Status}}' "$DB_CONTAINER" 2>/dev/null || echo "not created")"
  case "$db" in "running healthy") ok "Database running (healthy)";; *) warn "Database $db";; esac
}

cmd_logs() {
  local which="${1:-backend}" f
  case "$which" in backend|web) f="$LOG_DIR/$which.log";; *) die "Use: scripts/local.sh logs backend|web";; esac
  [ -f "$f" ] || die "No $which log yet (.local/logs/$which.log)"
  tail -n 50 -f "$f"
}

case "${1:-start}" in
  start)   cmd_start ;;
  demo)    cmd_demo ;;
  stop)    cmd_stop ;;
  restart) cmd_stop; cmd_start ;;
  status)  cmd_status ;;
  logs)    cmd_logs "${2:-backend}" ;;
  -h|--help|help) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//' ;;
  *) die "Unknown command '$1'. Use: start | demo | stop | restart | status | logs [backend|web]" ;;
esac
