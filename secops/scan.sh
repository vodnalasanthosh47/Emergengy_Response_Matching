#!/usr/bin/env bash
# Runs the security checks locally. Reports go to
# secops/reports/. Exits non-zero if any check fails its threshold.
#
#   secops/scan.sh            # go + client (no servers needed)
#   secops/scan.sh go         # gosec (medium and above fail) + govulncheck
#   secops/scan.sh java       # OWASP Dependency-Check (CVSS 7 and above fail; NVD_API_KEY speeds it up)
#   secops/scan.sh client     # npm audit (high and above fail)
#   secops/scan.sh sonar      # sends everything to SonarQube and checks its quality gates;
#                             # run tests/run-tests.sh first, for the coverage it reports
#   secops/scan.sh zap        # OWASP ZAP baseline scan of the running app
#
# sonar needs SonarQube running (docker compose -f local-setup/infra.compose.yml --profile secops up -d sonarqube)
# and SONAR_TOKEN (create one at http://localhost:9000 → My Account → Security).
# zap needs the app running (local-setup/run-all.sh); ZAP_TARGET defaults to the client dev server.
# ZAP_DOCKER_ARGS adds docker run options, e.g. to reach minikube's ingress:
#   ZAP_TARGET=http://relieflink.local ZAP_DOCKER_ARGS="--network minikube --add-host relieflink.local:192.168.49.2"
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REPORTS="$ROOT/secops/reports"
mkdir -p "$REPORTS"
GOBIN="$(go env GOPATH 2>/dev/null)/bin"
GO_MODULES=(storage-coordinator-service storage-node)
SPRING_SERVICES=(resource-service request-service matching-service notification-service)
SONAR_HOST_URL="${SONAR_HOST_URL:-http://localhost:9000}"
SONAR_MAVEN="org.sonarsource.scanner.maven:sonar-maven-plugin:5.1.0.4751:sonar"
SCANNER_IMAGE="sonarsource/sonar-scanner-cli:11.3"
ZAP_IMAGE="zaproxy/zap-stable:2.16.1"
failed=()

step() { printf '\n== %s\n' "$*"; }
fail() { failed+=("$1"); printf '   FAILED: %s\n' "$1"; }

need_go_tools() {
  [[ -x "$GOBIN/gosec" ]] || go install github.com/securego/gosec/v2/cmd/gosec@v2.30.0
  [[ -x "$GOBIN/govulncheck" ]] || go install golang.org/x/vuln/cmd/govulncheck@v1.10.0
}

scan_go() {
  need_go_tools
  for m in "${GO_MODULES[@]}"; do
    step "$m: gosec"
    # The report (every finding, for SonarQube) never fails; the second run fails on medium and above.
    (cd "$ROOT/$m" && "$GOBIN/gosec" -quiet -no-fail -fmt=sonarqube -out=gosec-report.json ./... \
      && "$GOBIN/gosec" -quiet -severity=medium -confidence=medium ./...) || fail "$m gosec"
    step "$m: govulncheck (known vulnerabilities this code can reach)"
    (cd "$ROOT/$m" && "$GOBIN/govulncheck" ./... | tee "$REPORTS/$m-govulncheck.txt" | tail -3) || fail "$m govulncheck"
  done
}

scan_java() {
  for s in "${SPRING_SERVICES[@]}"; do
    step "$s: OWASP Dependency-Check (CVSS 7 and above fail)"
    (cd "$ROOT/$s" && mvn -B -q org.owasp:dependency-check-maven:check) || fail "$s dependency-check"
    cp "$ROOT/$s/target/dependency-check-report.html" "$REPORTS/$s-dependency-check.html" 2>/dev/null
  done
}

scan_client() {
  step "client: npm audit (high and above fail)"
  (cd "$ROOT/client" && npm audit --audit-level=high) || fail "client npm audit"
}

scan_sonar() {
  : "${SONAR_TOKEN:?set SONAR_TOKEN (http://localhost:9000 → My Account → Security)}"
  for s in "${SPRING_SERVICES[@]}"; do
    step "$s → SonarQube"
    (cd "$ROOT/$s" && mvn -B -q -DskipTests "$SONAR_MAVEN" \
      -Dsonar.host.url="$SONAR_HOST_URL" -Dsonar.token="$SONAR_TOKEN" -Dsonar.qualitygate.wait=true) || fail "$s quality gate"
  done
  for dir in "${GO_MODULES[@]}" client; do
    step "$dir → SonarQube"
    # As the calling user, so its work folder (.scannerwork) stays removable by that user.
    docker run --rm --network host -u "$(id -u):$(id -g)" -v "$ROOT/$dir:/usr/src" -e SONAR_HOST_URL="$SONAR_HOST_URL" \
      -e SONAR_TOKEN="$SONAR_TOKEN" -e SONAR_USER_HOME=/tmp/.sonar "$SCANNER_IMAGE" -Dsonar.qualitygate.wait=true || fail "$dir quality gate"
  done
  echo "   results: $SONAR_HOST_URL/projects"
}

scan_zap() {
  local target="${ZAP_TARGET:-http://host.docker.internal:5173}"
  step "OWASP ZAP baseline scan of $target"
  # Passive scan only: it browses the app and reports what it sees (headers, cookies, leaks);
  # it does not attack. Rules listed in zap-rules.tsv are ignored or downgraded, with reasons.
  # shellcheck disable=SC2086 # ZAP_DOCKER_ARGS is a list of options
  docker run --rm --add-host host.docker.internal:host-gateway ${ZAP_DOCKER_ARGS:-} -v "$ROOT/secops:/zap/wrk:rw" -u "$(id -u)" \
    "$ZAP_IMAGE" zap-baseline.py -t "$target" -c zap-rules.tsv -r reports/zap-report.html -J reports/zap-report.json -I \
    || fail "zap baseline"
  echo "   report: $REPORTS/zap-report.html"
}

case "${1:-all}" in
  all) scan_go; scan_client ;;
  go) scan_go ;;
  java) scan_java ;;
  client) scan_client ;;
  sonar) scan_sonar ;;
  zap) scan_zap ;;
  *) echo "usage: $0 [all|go|java|client|sonar|zap]" >&2; exit 2 ;;
esac

echo
if (( ${#failed[@]} )); then
  printf '%d check(s) failed:\n' "${#failed[@]}"; printf '  %s\n' "${failed[@]}"; exit 1
fi
echo "all checks passed"
