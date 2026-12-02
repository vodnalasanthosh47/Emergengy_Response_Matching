#!/usr/bin/env bash
# Stops everything run-all.sh started. --wipe also deletes MongoDB data and the Coordinator's state.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
RUN="$HERE/run"

for pidfile in "$RUN"/*.pid; do
  [[ -e "$pidfile" ]] || continue
  name="$(basename "$pidfile" .pid)"
  pid="$(cat "$pidfile")"
  if kill -0 "$pid" 2>/dev/null; then
    pkill -TERM -P "$pid" 2>/dev/null   # children first (npm → vite)
    kill -TERM "$pid" 2>/dev/null && echo "stopped $name"
  fi
  rm -f "$pidfile"
done

if [[ "${1:-}" == "--wipe" ]]; then
  docker compose -f "$HERE/infra.compose.yml" --profile monitoring down -v
  rm -f "$RUN/coordinator-state.json"
  echo "data wiped"
else
  docker compose -f "$HERE/infra.compose.yml" --profile monitoring stop
fi
