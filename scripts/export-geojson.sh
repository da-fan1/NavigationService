#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# export-geojson.sh
#
# Convert an OpenStreetMap XML file into a GeoJSON FeatureCollection that can
# be visualised at https://geojson.io or in QGIS / Mapbox.
#
# Usage:
#   ./scripts/export-geojson.sh [INPUT_OSM] [OUTPUT_GEOJSON]
#
# Defaults:
#   INPUT_OSM      ./data/lower-manhattan.osm   (download with scripts/fetch-osm.sh)
#   OUTPUT_GEOJSON ./output/<input name>.geojson
#
# Examples:
#   ./scripts/export-geojson.sh
#   ./scripts/export-geojson.sh data/sf-downtown.osm
#   ./scripts/export-geojson.sh /tmp/my-city.osm /tmp/my-city.geojson
# ─────────────────────────────────────────────────────────────────────────────
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

INPUT_OSM="${1:-${REPO_ROOT}/data/lower-manhattan.osm}"
OUTPUT_GEOJSON="${2:-${REPO_ROOT}/output/$(basename "${INPUT_OSM}" .osm).geojson}"

echo "════════════════════════════════════════"
echo "  OSM → GeoJSON Exporter"
echo "════════════════════════════════════════"
echo "  Input  : ${INPUT_OSM}"
echo "  Output : ${OUTPUT_GEOJSON}"
echo ""

# ── Validate input ────────────────────────────────────────────────────────────
if [ ! -f "${INPUT_OSM}" ]; then
  echo "ERROR: Input file not found: ${INPUT_OSM}" >&2
  echo "       Download sample data first:  ./scripts/fetch-osm.sh" >&2
  exit 1
fi

# Maven runs from the repo root, so make both paths absolute.
mkdir -p "$(dirname "${OUTPUT_GEOJSON}")"
INPUT_OSM="$(cd "$(dirname "${INPUT_OSM}")" && pwd)/$(basename "${INPUT_OSM}")"
OUTPUT_GEOJSON="$(cd "$(dirname "${OUTPUT_GEOJSON}")" && pwd)/$(basename "${OUTPUT_GEOJSON}")"

# ── Find mvn ─────────────────────────────────────────────────────────────────
MVN="${REPO_ROOT}/mvnw"
if [ ! -f "${MVN}" ]; then
  MVN="$(command -v mvn 2>/dev/null || true)"
  if [ -z "${MVN}" ]; then
    echo "ERROR: Maven not found. Install Maven or ensure mvnw exists." >&2
    exit 1
  fi
fi

# ── Build navigation-core (skip tests for speed) ─────────────────────────────
echo "Building navigation-core…"
"${MVN}" -pl navigation-core -am install -DskipTests -q \
  -f "${REPO_ROOT}/pom.xml"

# ── Run the exporter ──────────────────────────────────────────────────────────
echo "Converting…"
"${MVN}" -pl navigation-core -q \
  -f "${REPO_ROOT}/pom.xml" \
  exec:java \
  -Dexec.mainClass="com.navigation.core.export.GraphToGeoJson" \
  -Dexec.args="'${INPUT_OSM}' '${OUTPUT_GEOJSON}'"

# ── Summary ───────────────────────────────────────────────────────────────────
if [ -f "${OUTPUT_GEOJSON}" ]; then
  SIZE_KB=$(( $(wc -c < "${OUTPUT_GEOJSON}") / 1024 ))
  echo ""
  echo "✓ Done!  ${OUTPUT_GEOJSON}  (${SIZE_KB} KB)"
  echo ""
  echo "Visualise it:"
  echo "  • Drag & drop into https://geojson.io"
  echo "  • Or open in QGIS: Layer → Add Layer → Add Vector Layer"
else
  echo "ERROR: Output file was not created." >&2
  exit 1
fi
