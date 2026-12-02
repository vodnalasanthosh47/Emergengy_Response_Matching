#!/usr/bin/env bash
# Storage failover under load (test 22): steady traffic runs while one shard's primary storage node
# is killed. The Coordinator should promote the replica within about 6 s and writes continue; k6
# then reports how many requests failed in the meantime.
#
#   tests/k6/resilience/storage-failover.sh               # local stack (local/run-all.sh)
#   TARGET=k8s NAMESPACE=relieflink tests/k6/resilience/storage-failover.sh
#
# Settings: SHARD (0), KILL_AFTER (60 s into the run), DURATION (5m), VUS (20). On Kubernetes the
# storage pod is assumed to be named like its node ID (e.g. storage-0-a); the Coordinator must be
# reachable at COORDINATOR_URL (kubectl port-forward svc/coordinator 8091:8080).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
TARGET="${TARGET:-local}"
SHARD="${SHARD:-0}"
KILL_AFTER="${KILL_AFTER:-60}"
COORDINATOR_URL="${COORDINATOR_URL:-http://localhost:8091}"
INTERNAL_TOKEN="${INTERNAL_TOKEN:-local-dev-token}"
NAMESPACE="${NAMESPACE:-relieflink}"

cluster() { curl -fsS -H "X-Internal-Token: $INTERNAL_TOKEN" "$COORDINATOR_URL/internal/cluster"; }
primary_of() { cluster | python3 -c "import json,sys; print(next(s['primary'] for s in json.load(sys.stdin)['shards'] if s['shardId']==$1))"; }
address_of() { cluster | python3 -c "import json,sys; print(next(n['address'] for n in json.load(sys.stdin)['nodes'] if n['nodeId']=='$1'))"; }

before="$(primary_of "$SHARD")"
echo "== shard $SHARD primary before: $before"

k6 run -e DURATION="${DURATION:-5m}" -e VUS="${VUS:-20}" "$HERE/steady-traffic.test.js" &
k6_pid=$!

sleep "$KILL_AFTER"
echo "== killing $before"
if [[ "$TARGET" == "k8s" ]]; then
  kubectl delete pod "$before" -n "$NAMESPACE" --wait=false
else
  addr="$(address_of "$before")"
  kill "$(cat "$ROOT/local/run/$before.pid")"
fi
killed_at=$(date +%s)

# How long until the Coordinator names a new primary?
for _ in $(seq 1 60); do
  now="$(primary_of "$SHARD" || true)"
  if [[ -n "$now" && "$now" != "$before" ]]; then
    echo "== new primary: $now after $(( $(date +%s) - killed_at )) s"
    break
  fi
  sleep 1
done

status=0
wait "$k6_pid" || status=$?

if [[ "$TARGET" != "k8s" ]]; then
  # Bring the old primary back as a replica (Kubernetes recreates the pod on its own).
  port="${addr##*:}"
  node_letter="${before##*-}"
  echo "== restarting $before on port $port; it syncs from the new primary"
  nohup env PORT="$port" SHARD_ID="$SHARD" NODE_ID="$before" NODE_ADDRESS="$addr" \
    COORDINATOR_URL="$COORDINATOR_URL" INTERNAL_TOKEN="$INTERNAL_TOKEN" \
    MONGO_URI="mongodb://localhost:27017" MONGO_DB="storage_${SHARD}_${node_letter}" \
    "$ROOT/local/run/bin/storage-node" >>"$ROOT/local/logs/$before.log" 2>&1 &
  echo $! >"$ROOT/local/run/$before.pid"
fi

echo "== k6 exit code: $status (0 = users barely noticed; 99 = too many failed requests)"
exit "$status"
