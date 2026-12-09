#!/usr/bin/env bash
# Builds, scans and pushes the seven ReliefLink images. Used by the Jenkins pipeline; runs the
# same way by hand.
#
#   deploy/images.sh build TAG [NAME...]  # builds humanoid2005/relieflink-<name>:TAG and :latest
#                                         # (all seven, or just the named ones)
#   deploy/images.sh names        # lists the image names (the pipeline builds one per branch)
#   deploy/images.sh scan TAG     # Trivy: fixable HIGH/CRITICAL vulnerabilities fail
#   deploy/images.sh push TAG     # pushes TAG and latest (run docker login first)
#   deploy/images.sh clean TAG    # removes this machine's copies of older tags
#
# REGISTRY overrides the Docker Hub account; VITE_GEOAPIFY_KEY is passed to the client build.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REGISTRY="${REGISTRY:-humanoid2005}"
TRIVY_IMAGE="aquasec/trivy:0.76.2"

# image name → source folder
declare -A IMAGES=(
  [coordinator]=storage-coordinator-service
  [storage-node]=storage-node
  [resource-service]=resource-service
  [request-service]=request-service
  [matching-service]=matching-service
  [notification-service]=notification-service
  [client]=client
)
ORDER=(coordinator storage-node resource-service request-service matching-service notification-service client)

repo() { echo "$REGISTRY/relieflink-$1"; }

build() {
  local tag="$1"; shift
  (( $# )) || set -- "${ORDER[@]}"
  for name in "$@"; do
    [[ -n "${IMAGES[$name]:-}" ]] || { echo "unknown image: $name" >&2; exit 2; }
    printf '\n== build %s:%s\n' "$(repo "$name")" "$tag"
    local args=()
    [[ $name == client ]] && args=(--build-arg "VITE_GEOAPIFY_KEY=${VITE_GEOAPIFY_KEY:-}")
    docker build "${args[@]}" -t "$(repo "$name"):$tag" -t "$(repo "$name"):latest" "$ROOT/${IMAGES[$name]}"
  done
}

scan() {
  mkdir -p "$ROOT/secops/reports"
  local failed=()
  for name in "${ORDER[@]}"; do
    printf '\n== trivy %s:%s\n' "$(repo "$name")" "$1"
    # Unfixed vulnerabilities are listed but do not fail: there is no version to move to yet.
    # Accepted ones, each with a reason and an expiry date, are in secops/trivyignore.yaml.
    docker run --rm -v /var/run/docker.sock:/var/run/docker.sock -v trivy-cache:/root/.cache \
      -v "$ROOT/secops/trivyignore.yaml:/trivyignore.yaml:ro" \
      "$TRIVY_IMAGE" image --quiet --scanners vuln --severity HIGH,CRITICAL --ignore-unfixed --exit-code 1 \
      --ignorefile /trivyignore.yaml \
      "$(repo "$name"):$1" | tee "$ROOT/secops/reports/trivy-$name.txt" || failed+=("$name")
  done
  if (( ${#failed[@]} )); then
    echo "fixable HIGH/CRITICAL vulnerabilities in: ${failed[*]}" >&2
    exit 1
  fi
}

push() {
  for name in "${ORDER[@]}"; do
    docker push -q "$(repo "$name"):$1"
    docker push -q "$(repo "$name"):latest"
  done
}

# The images live on Docker Hub; keep only this build's locally, so the disk does not fill up.
clean() {
  for name in "${ORDER[@]}"; do
    docker images --format '{{.Repository}}:{{.Tag}}' "$(repo "$name")" \
      | grep -vE ":($1|latest)$" | xargs -r docker rmi -f >/dev/null
  done
  docker image prune -f >/dev/null
}

case "${1:-}" in
  build) [[ -n "${2:-}" ]] || { echo "usage: $0 build TAG [NAME...]" >&2; exit 2; }; shift; build "$@" ;;
  scan|push|clean) [[ -n "${2:-}" ]] || { echo "usage: $0 $1 TAG" >&2; exit 2; }; "$1" "$2" ;;
  names) printf '%s\n' "${ORDER[@]}" ;;
  *) echo "usage: $0 build|scan|push|clean TAG, or $0 names" >&2; exit 2 ;;
esac
