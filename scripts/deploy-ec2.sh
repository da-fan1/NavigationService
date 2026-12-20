#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# deploy-ec2.sh
#
# Run the map-converter container on an EC2 instance.
#
# Assumptions:
#   • EC2 instance has an IAM Instance Profile with S3 write access (see below).
#   • Docker is installed (this script can install it if not present).
#   • The repo is cloned on the instance (or the image is pulled from ECR).
#   • The OSM source file is already on the instance (e.g. on an EBS volume
#     or downloaded from S3 with `aws s3 cp`).
#
# IAM Instance Profile – minimum S3 policy required
# (HeadBucket is authorised by s3:ListBucket; there is no "s3:HeadBucket" action):
#   {
#     "Effect": "Allow",
#     "Action": ["s3:ListBucket", "s3:PutObject"],
#     "Resource": [
#       "arn:aws:s3:::YOUR_BUCKET_NAME",
#       "arn:aws:s3:::YOUR_BUCKET_NAME/*"
#     ]
#   }
#
# Usage:
#   chmod +x scripts/deploy-ec2.sh
#   ./scripts/deploy-ec2.sh \
#       --region     lower-manhattan \
#       --osm-file   /data/osm/lower-manhattan.osm \
#       --bucket     my-navigation-maps \
#       --aws-region us-east-1
# ─────────────────────────────────────────────────────────────────────────────
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

# ── Parse arguments ───────────────────────────────────────────────────────────
CONVERTER_REGION_NAME=""
OSM_FILE_HOST_PATH=""
CONVERTER_S3_BUCKET=""
CONVERTER_AWS_REGION="us-east-1"
CONVERTER_S3_OUTPUT_PREFIX="maps/"

usage() {
  echo "Usage: $0 --region NAME --osm-file PATH --bucket BUCKET [--aws-region REGION] [--prefix PREFIX]"
  exit 1
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --region)      CONVERTER_REGION_NAME="$2";    shift 2 ;;
    --osm-file)    OSM_FILE_HOST_PATH="$2";       shift 2 ;;
    --bucket)      CONVERTER_S3_BUCKET="$2";      shift 2 ;;
    --aws-region)  CONVERTER_AWS_REGION="$2";     shift 2 ;;
    --prefix)      CONVERTER_S3_OUTPUT_PREFIX="$2"; shift 2 ;;
    *) usage ;;
  esac
done

[[ -z "${CONVERTER_REGION_NAME}" ]] && { echo "ERROR: --region is required"; usage; }
[[ -z "${OSM_FILE_HOST_PATH}"    ]] && { echo "ERROR: --osm-file is required"; usage; }
[[ -z "${CONVERTER_S3_BUCKET}"   ]] && { echo "ERROR: --bucket is required"; usage; }

# ── Validate OSM file ─────────────────────────────────────────────────────────
if [[ ! -f "${OSM_FILE_HOST_PATH}" ]]; then
  echo "ERROR: OSM file not found: ${OSM_FILE_HOST_PATH}" >&2
  exit 1
fi

echo "════════════════════════════════════════════════════════"
echo "  map-converter  EC2 Deployment"
echo "════════════════════════════════════════════════════════"
echo "  Region name  : ${CONVERTER_REGION_NAME}"
echo "  OSM file     : ${OSM_FILE_HOST_PATH}"
echo "  S3 target    : s3://${CONVERTER_S3_BUCKET}/${CONVERTER_S3_OUTPUT_PREFIX}${CONVERTER_REGION_NAME}.pb"
echo "  AWS region   : ${CONVERTER_AWS_REGION}"
if [[ -n "${AWS_ACCESS_KEY_ID:-}" ]]; then
  echo "  Credentials  : AWS_ACCESS_KEY_ID from this shell"
else
  echo "  Credentials  : IAM Instance Profile (no static keys needed)"
fi
echo ""

# ── Install Docker if missing ─────────────────────────────────────────────────
if ! command -v docker &>/dev/null; then
  echo "Docker not found – installing via convenience script…"
  curl -fsSL https://get.docker.com | sh
  sudo usermod -aG docker "${USER}"
  echo "Docker installed. You may need to log out and back in for group changes."
fi

docker info > /dev/null 2>&1 || { echo "ERROR: Docker daemon not running."; exit 1; }

COMPOSE_FILE="${REPO_ROOT}/map-converter/docker-compose.yml"
# Used by docker-compose.yml for the volume mount.
export OSM_FILE_HOST_PATH="$(cd "$(dirname "${OSM_FILE_HOST_PATH}")" && pwd)/$(basename "${OSM_FILE_HOST_PATH}")"

# ── Build the image ───────────────────────────────────────────────────────────
echo "Building Docker image (this takes ~2 min on first run)…"
docker compose -f "${COMPOSE_FILE}" build map-converter

# ── Run the converter ─────────────────────────────────────────────────────────
# On EC2 with an Instance Profile no AWS keys are passed — the SDK fetches
# temporary credentials from IMDS. `-e NAME` (without a value) forwards a
# variable only if it is set in this shell, so exported keys still work elsewhere.
echo "Running converter…"
docker compose -f "${COMPOSE_FILE}" run --rm \
  -e CONVERTER_REGION_NAME="${CONVERTER_REGION_NAME}" \
  -e CONVERTER_S3_BUCKET="${CONVERTER_S3_BUCKET}" \
  -e CONVERTER_S3_OUTPUT_PREFIX="${CONVERTER_S3_OUTPUT_PREFIX}" \
  -e CONVERTER_AWS_REGION="${CONVERTER_AWS_REGION}" \
  -e AWS_ACCESS_KEY_ID -e AWS_SECRET_ACCESS_KEY -e AWS_SESSION_TOKEN \
  map-converter

echo ""
echo "✓ Conversion complete."
echo "  Output: s3://${CONVERTER_S3_BUCKET}/${CONVERTER_S3_OUTPUT_PREFIX}${CONVERTER_REGION_NAME}.pb"
echo ""
echo "Verify with:"
echo "  aws s3 ls s3://${CONVERTER_S3_BUCKET}/${CONVERTER_S3_OUTPUT_PREFIX} --region ${CONVERTER_AWS_REGION}"
