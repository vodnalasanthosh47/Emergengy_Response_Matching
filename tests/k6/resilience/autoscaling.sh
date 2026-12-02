#!/usr/bin/env bash
# Autoscaling (test 24, Kubernetes): the stress test ramps traffic up while this script records,
# every 15 s, how many replicas each HorizontalPodAutoscaler asked for and their CPU. Expect the
# replicas to grow as load rises, response times to recover, and replicas to shrink afterwards.
#
#   tests/k6/resilience/autoscaling.sh
#
# Needs metrics-server (minikube addons enable metrics-server) and an HPA per service.
# The replica log is written to tests/k6/resilience/autoscaling-<time>.log.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
NAMESPACE="${NAMESPACE:-relieflink}"
BASE_URL="${BASE_URL:-http://localhost}"
LOG="$HERE/autoscaling-$(date +%Y%m%d-%H%M%S).log"

kubectl get hpa -n "$NAMESPACE"

(
  while true; do
    echo "--- $(date +%T)"
    kubectl get hpa -n "$NAMESPACE" --no-headers \
      -o custom-columns=NAME:.metadata.name,REPLICAS:.status.currentReplicas,DESIRED:.status.desiredReplicas,CPU:.status.currentMetrics[0].resource.current.averageUtilization
    sleep 15
  done
) >"$LOG" 2>&1 &
watcher=$!
trap 'kill $watcher 2>/dev/null || true' EXIT

status=0
k6 run -e BASE_URL="$BASE_URL" -e STEP="${STEP:-3m}" "$HERE/../performance/stress.test.js" || status=$?

echo "== replica history: $LOG"
tail -n 20 "$LOG"
exit "$status"
