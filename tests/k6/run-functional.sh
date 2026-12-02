#!/usr/bin/env bash
# Runs every functional test once and prints one line per test. Exits non-zero if any failed,
# so it can be a pipeline stage. Extra arguments go to k6, e.g. -e BASE_URL=http://relieflink.local
#
#   tests/k6/run-functional.sh
#   SKIP="password-reset" tests/k6/run-functional.sh -e BASE_URL=http://relieflink.local -e SKIP_INTERNAL=1
set -uo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SKIP="${SKIP:-}"
failed=()

for test in "$HERE"/functional/*.test.js; do
  name="$(basename "$test" .test.js)"
  if [[ " $SKIP " == *" $name "* ]]; then
    printf '  skip  %s\n' "$name"; continue
  fi
  if k6 run --quiet "$@" "$test" >"/tmp/k6-$name.log" 2>&1; then
    printf '  ok    %s\n' "$name"
  else
    printf '  FAIL  %s  (log: /tmp/k6-%s.log)\n' "$name" "$name"
    failed+=("$name")
  fi
done

echo
if (( ${#failed[@]} )); then
  echo "${#failed[@]} failed: ${failed[*]}"; exit 1
fi
echo "all functional tests passed"
