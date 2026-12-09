#!/usr/bin/env bash
# Runs the end-to-end suite (local-setup/e2e.mjs) and the k6 functional tests against the
# Kubernetes deployment. The services are reached through port-forwards on 180xx ports, so this
# never clashes with a local run; kubectl uses the current KUBECONFIG.
#
#   tests/run-cluster-tests.sh            # both
#   tests/run-cluster-tests.sh e2e        # end-to-end only
#   tests/run-cluster-tests.sh k6         # k6 functional only
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NS="${APP_NAMESPACE:-relieflink}"
PIDS=()
trap 'kill "${PIDS[@]}" 2>/dev/null' EXIT

forward() { # service local-port service-port
  kubectl -n "$NS" port-forward "svc/$1" "$2:$3" >/dev/null 2>&1 & PIDS+=($!)
}
forward resource-service 18082 8082
forward request-service 18083 8083
forward matching-service 18084 8084
forward notification-service 18085 8085
forward coordinator 18091 8080
forward mailpit 18025 8025
for port in 18082 18083 18084 18085 18091 18025; do
  for _ in $(seq 1 20); do (exec 3<>/dev/tcp/127.0.0.1/$port) 2>/dev/null && break; sleep 0.5; done
done

export RESOURCE_URL=http://localhost:18082 REQUEST_URL=http://localhost:18083 \
  MATCHING_URL=http://localhost:18084 NOTIFY_URL=http://localhost:18085 \
  COORDINATOR_URL=http://localhost:18091 MAILPIT_URL=http://localhost:18025
INTERNAL_TOKEN="$(kubectl -n "$NS" get secret relieflink-secrets -o jsonpath='{.data.INTERNAL_TOKEN}' | base64 -d)"
export INTERNAL_TOKEN
failed=()

if [[ "${1:-all}" == all || "$1" == e2e ]]; then
  printf '\n== end-to-end suite\n'
  # Node 20 has WebSocket behind this flag (the GPS socket test needs it)
  node --experimental-websocket "$ROOT/local-setup/e2e.mjs" || failed+=(e2e)
fi
if [[ "${1:-all}" == all || "$1" == k6 ]]; then
  printf '\n== k6 functional tests\n'
  # k6 reads the URLs and the token exported above
  "$ROOT/tests/k6/run-functional.sh" --include-system-env-vars || failed+=(k6)
fi

echo
if (( ${#failed[@]} )); then echo "failed: ${failed[*]}"; exit 1; fi
echo "all cluster tests passed"
