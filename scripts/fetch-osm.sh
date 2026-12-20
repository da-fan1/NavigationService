#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# fetch-osm.sh
#
# Download the road network of one or more city areas from the Overpass API
# as OSM XML (.osm), ready for the converter.
#
# Usage:
#   ./scripts/fetch-osm.sh --list                       # show available cities
#   ./scripts/fetch-osm.sh                              # download all cities
#   ./scripts/fetch-osm.sh lower-manhattan sf-downtown  # download selected cities
#   ./scripts/fetch-osm.sh --upload s3://my-bucket/raw/ # download all, then upload
#   ./scripts/fetch-osm.sh --force sf-downtown          # re-download even if present
#
# Files that already exist in data/ are not downloaded again (use --force).
# Public Overpass servers are often busy; if a city fails, just re-run the script.
#
# Output:
#   data/<city>.osm  (data/ is git-ignored)
#
# Only ways tagged highway=* (plus the nodes they reference) are downloaded,
# which keeps the files small while containing everything the graph builder needs.
# ─────────────────────────────────────────────────────────────────────────────
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
DATA_DIR="${REPO_ROOT}/data"
# Public Overpass instances, tried in order. Override with OVERPASS_URL=...
OVERPASS_URLS="${OVERPASS_URL:-https://overpass-api.de/api/interpreter https://overpass.private.coffee/api/interpreter https://overpass.kumi.systems/api/interpreter}"
# Overpass rejects requests without a descriptive User-Agent (HTTP 406).
USER_AGENT="NavigationService-course/1.0 (scripts/fetch-osm.sh)"

ALL_CITIES="lower-manhattan sf-downtown seattle-downtown boston-downtown"

# Bounding box per city: south,west,north,east (decimal degrees).
city_bbox() {
  case "$1" in
    lower-manhattan)  echo "40.6818,-74.0213,40.7309,-73.9836" ;;
    sf-downtown)      echo "37.7740,-122.4250,37.8000,-122.3900" ;;
    seattle-downtown) echo "47.5950,-122.3500,47.6200,-122.3200" ;;
    boston-downtown)  echo "42.3480,-71.0700,42.3650,-71.0500" ;;
    *)                echo "" ;;
  esac
}

usage() {
  echo "Usage: $0 [--list] [--force] [--upload s3://bucket/prefix/] [city ...]"
  echo "Cities: ${ALL_CITIES}"
  exit 1
}

UPLOAD_URI=""
FORCE=false
CITIES=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --list)
      for c in ${ALL_CITIES}; do printf "  %-18s bbox=%s\n" "$c" "$(city_bbox "$c")"; done
      exit 0 ;;
    --upload)
      [[ $# -ge 2 ]] || usage
      UPLOAD_URI="$2"; shift 2 ;;
    --force) FORCE=true; shift ;;
    -h|--help) usage ;;
    *) CITIES+=("$1"); shift ;;
  esac
done
[[ ${#CITIES[@]} -eq 0 ]] && read -r -a CITIES <<< "${ALL_CITIES}"

if [[ -n "${UPLOAD_URI}" ]]; then
  [[ "${UPLOAD_URI}" == s3://* ]] || { echo "ERROR: --upload expects s3://bucket/prefix/" >&2; exit 1; }
  [[ "${UPLOAD_URI}" == */ ]] || UPLOAD_URI="${UPLOAD_URI}/"
  command -v aws >/dev/null 2>&1 || { echo "ERROR: aws CLI not found (needed for --upload)" >&2; exit 1; }
fi

mkdir -p "${DATA_DIR}"

# download <city> <bbox> <output-file>
download() {
  local city="$1" bbox="$2" out="$3" url
  local query="[out:xml][timeout:180][bbox:${bbox}];(way[\"highway\"];>;);out body;"

  for url in ${OVERPASS_URLS}; do
    # --retry covers 429/5xx ("server at capacity") with exponential backoff.
    if curl -fsS --retry 4 --retry-delay 5 --max-time 300 \
            -A "${USER_AGENT}" \
            -o "${out}.tmp" \
            --data-urlencode "data=${query}" \
            "${url}"; then
      # Overpass reports timeouts / quota errors inside a 200 response.
      if grep -q "<way " "${out}.tmp" && ! grep -q 'runtime error' "${out}.tmp"; then
        mv "${out}.tmp" "${out}"
        return 0
      fi
    fi
    echo "  ${url} failed, trying next Overpass server…" >&2
  done

  echo "ERROR: could not download road data for ${city} from any Overpass server." >&2
  [[ -f "${out}.tmp" ]] && { head -c 600 "${out}.tmp" >&2; echo >&2; }
  rm -f "${out}.tmp"
  return 1
}

for city in "${CITIES[@]}"; do
  bbox="$(city_bbox "${city}")"
  if [[ -z "${bbox}" ]]; then
    echo "ERROR: unknown city '${city}'. Available: ${ALL_CITIES}" >&2
    exit 1
  fi

  out="${DATA_DIR}/${city}.osm"
  echo "→ ${city}  (bbox ${bbox})"

  if [[ -s "${out}" && "${FORCE}" != true ]]; then
    echo "  already present: ${out} (use --force to re-download)"
  else
    download "${city}" "${bbox}" "${out}" || exit 1
    echo "  saved ${out} ($(( $(wc -c < "${out}") / 1024 )) KB)"
    # Be polite to the public Overpass instance between requests.
    sleep 2
  fi

  if [[ -n "${UPLOAD_URI}" ]]; then
    aws s3 cp "${out}" "${UPLOAD_URI}${city}.osm" --only-show-errors
    echo "  uploaded ${UPLOAD_URI}${city}.osm"
  fi
done

echo "Done."
