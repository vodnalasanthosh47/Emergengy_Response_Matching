#!/usr/bin/env bash
# Starts the whole system on this machine for a local test run:
#   containers: RabbitMQ, MongoDB, Mailpit (infra.compose.yml)
#   host:       Coordinator, 6 storage nodes (3 shards × 2), Resource, Request, Matching and
#               Notification services, and the client dev server.
# Logs go to local/logs/<name>.log (JSON lines); stop everything with ./stop-all.sh.
# MONITORING=1 also starts Prometheus, Alertmanager, Loki, Alloy and Grafana (local/monitoring).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$HERE")"
LOGS="$HERE/logs"
RUN="$HERE/run"
mkdir -p "$LOGS" "$RUN/bin"

COORD_PORT=8091   # 8080 is often taken (Jenkins); every service is pointed here instead
export COORDINATOR_URL="http://localhost:$COORD_PORT"
export INTERNAL_TOKEN="local-dev-token"
# JSON logs everywhere, so Loki can search them by field (requestId, level, ...)
export LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs   # Spring services
export LOG_FORMAT=json                         # Coordinator and storage nodes
PROFILES=()
[[ -n "${MONITORING:-}" ]] && PROFILES=(--profile monitoring)
# The snap's `go` launcher can fail under snap-confine; the toolchain inside the snap still works
if ! go version >/dev/null 2>&1 && [[ -x /snap/go/current/bin/go ]]; then
  export PATH="/snap/go/current/bin:$PATH"
fi

step() { printf '\n== %s\n' "$*"; }

# start NAME COMMAND... : runs it in the background with its log and pid file
start() {
  local name="$1"; shift
  if [[ -f "$RUN/$name.pid" ]] && kill -0 "$(cat "$RUN/$name.pid")" 2>/dev/null; then
    echo "   $name already running"; return
  fi
  nohup "$@" >"$LOGS/$name.log" 2>&1 &
  echo $! >"$RUN/$name.pid"
  echo "   $name started (pid $!, log local/logs/$name.log)"
}

# wait_http NAME URL : waits until URL answers 2xx
wait_http() {
  for _ in $(seq 1 90); do
    if curl -fsS -o /dev/null "$2" 2>/dev/null; then echo "   $1 is up"; return; fi
    sleep 1
  done
  echo "   $1 did not come up; see local/logs/$1.log" >&2; exit 1
}

step "Containers (RabbitMQ, MongoDB, Mailpit${MONITORING:+, monitoring})"
docker compose -f "$HERE/infra.compose.yml" "${PROFILES[@]}" up -d --wait

step "Building"
(cd "$ROOT/storage-coordinator-service" && go build -o "$RUN/bin/coordinator" .)
(cd "$ROOT/storage-node" && go build -o "$RUN/bin/storage-node" .)
for svc in resource-service request-service matching-service notification-service; do
  (cd "$ROOT/$svc" && mvn -B -q -DskipTests package)
done
(cd "$ROOT/client" && [[ -d node_modules ]] || npm ci --silent)
echo "   built"

step "Coordinator and storage nodes"
start coordinator env PORT=$COORD_PORT STATE_FILE="$RUN/coordinator-state.json" "$RUN/bin/coordinator"
wait_http coordinator "http://localhost:$COORD_PORT/health"
port=8101
for shard in 0 1 2; do
  for node in a b; do
    start "storage-$shard-$node" env PORT=$port SHARD_ID=$shard NODE_ID="storage-$shard-$node" \
      NODE_ADDRESS="http://localhost:$port" MONGO_URI="mongodb://localhost:27017" MONGO_DB="storage_${shard}_${node}" \
      "$RUN/bin/storage-node"
    port=$((port + 1))
  done
done

step "Spring services (RabbitMQ topology comes from deploy/rabbitmq/definitions.json)"
jar() { echo "$ROOT/$1/target/$1-0.1.0.jar"; }
start resource-service env PORT=8082 MAIL_HOST=localhost MAIL_PORT=1025 java -jar "$(jar resource-service)"
start request-service env PORT=8083 java -jar "$(jar request-service)"
start matching-service env PORT=8084 java -jar "$(jar matching-service)"
start notification-service env PORT=8085 HOSTNAME=local-notif java -jar "$(jar notification-service)"
for svc in resource-service:8082 request-service:8083 matching-service:8084 notification-service:8085; do
  wait_http "${svc%%:*}" "http://localhost:${svc##*:}/actuator/health/liveness"
done

step "Client"
start client npm --prefix "$ROOT/client" run dev -- --host 127.0.0.1 --strictPort
wait_http client "http://localhost:5173/"

cat <<MSG

All up.
  App:          http://localhost:5173
  Emails:       http://localhost:8025   (password-reset codes land here)
  RabbitMQ UI:  http://localhost:15672  (guest / guest)
  Cluster:      curl -s -H "X-Internal-Token: $INTERNAL_TOKEN" localhost:$COORD_PORT/internal/cluster
Stop with: local/stop-all.sh   (add --wipe to also delete the data)
MSG
if [[ -n "${MONITORING:-}" ]]; then
  cat <<MSG
  Grafana:      http://localhost:3000   (dashboards in the ReliefLink folder; admin / admin to edit)
  Prometheus:   http://localhost:9090   (alerts: /alerts; alert emails land in Mailpit)
MSG
fi
