#!/usr/bin/env bash
# Pod restart and rolling update under load (test 23, Kubernetes): steady traffic runs while a
# service's pods are restarted one by one, as in a new release. With readiness probes and more
# than one replica, (almost) no request should fail.
#
#   DEPLOYMENT=request-service tests/k6/resilience/pod-restart.sh
#   MODE=delete DEPLOYMENT=notification-service tests/k6/resilience/pod-restart.sh
#
# MODE=rollout (default) runs `kubectl rollout restart`; MODE=delete deletes one pod outright,
# like a crash. Point the test at the ingress with BASE_URL (default http://localhost).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
NAMESPACE="${NAMESPACE:-relieflink}"
DEPLOYMENT="${DEPLOYMENT:-request-service}"
MODE="${MODE:-rollout}"
ACT_AFTER="${ACT_AFTER:-60}"
BASE_URL="${BASE_URL:-http://localhost}"

kubectl get deployment "$DEPLOYMENT" -n "$NAMESPACE" >/dev/null

k6 run -e BASE_URL="$BASE_URL" -e DURATION="${DURATION:-5m}" -e VUS="${VUS:-20}" "$HERE/steady-traffic.test.js" &
k6_pid=$!

sleep "$ACT_AFTER"
if [[ "$MODE" == "delete" ]]; then
  pod="$(kubectl get pods -n "$NAMESPACE" -l app="$DEPLOYMENT" -o jsonpath='{.items[0].metadata.name}')"
  echo "== deleting pod $pod"
  kubectl delete pod "$pod" -n "$NAMESPACE" --wait=false
else
  echo "== rolling restart of $DEPLOYMENT"
  kubectl rollout restart deployment/"$DEPLOYMENT" -n "$NAMESPACE"
  kubectl rollout status deployment/"$DEPLOYMENT" -n "$NAMESPACE" --timeout=5m
fi

status=0
wait "$k6_pid" || status=$?
kubectl get pods -n "$NAMESPACE" -l app="$DEPLOYMENT"
echo "== k6 exit code: $status (0 = users barely noticed; 99 = too many failed requests)"
exit "$status"
