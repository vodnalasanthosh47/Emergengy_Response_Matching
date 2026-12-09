#!/usr/bin/env bash
# Runs every test that needs no running system, with coverage (which SonarQube reads later).
# The end-to-end and k6 tests need the whole app up: local-setup/e2e.mjs, tests/k6/run-functional.sh.
#
#   tests/run-tests.sh            # go + java + client
#   tests/run-tests.sh go         # both Go modules: unit tests and the HTTP tests in tests/
#   tests/run-tests.sh java       # the four Spring services: unit and Spring Boot integration tests
#   tests/run-tests.sh java request-service   # just the named service(s)
#   tests/run-tests.sh client     # the React client (vitest)
#
# The client needs its dependencies installed first (npm ci in client/).
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REPORTS="$ROOT/secops/reports"
mkdir -p "$REPORTS"
GO_MODULES=(storage-coordinator-service storage-node)
SPRING_SERVICES=(resource-service request-service matching-service notification-service)
failed=()

step() { printf '\n== %s\n' "$*"; }
fail() { failed+=("$1"); printf '   FAILED: %s\n' "$1"; }

test_go() {
  for m in "${GO_MODULES[@]}"; do
    step "$m: tests with coverage"
    (cd "$ROOT/$m" && go test -coverprofile=coverage.out -coverpkg=./... ./...) || fail "$m tests"
  done
}

test_java() {
  for s in "$@"; do
    step "$s: tests with coverage"
    # Full log in the reports; the end of it on failure, where Maven names the failing tests.
    (cd "$ROOT/$s" && mvn -B -q verify >"$REPORTS/$s-build.log" 2>&1) \
      || { tail -40 "$REPORTS/$s-build.log"; fail "$s tests (see $REPORTS/$s-build.log)"; }
  done
}

test_client() {
  step "client: tests with coverage"
  (cd "$ROOT/client" && npm run -s test:coverage) || fail "client tests"
}

case "${1:-all}" in
  all) test_go; test_java "${SPRING_SERVICES[@]}"; test_client ;;
  go) test_go ;;
  java) shift; (( $# )) || set -- "${SPRING_SERVICES[@]}"; test_java "$@" ;;
  client) test_client ;;
  *) echo "usage: $0 [all|go|java|client]" >&2; exit 2 ;;
esac

echo
if (( ${#failed[@]} )); then
  printf '%d test run(s) failed:\n' "${#failed[@]}"; printf '  %s\n' "${failed[@]}"; exit 1
fi
echo "all tests passed"
