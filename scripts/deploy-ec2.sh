#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# deploy-ec2.sh
#
# Run the map-converter container on an EC2 instance.
#
# Assumptions:
#   • EC2 instance has an IAM Instance Profile with S3 write access (see below).
#   • Docker is installed (this script installs it if missing – dnf on
#     Amazon Linux 2023, get.docker.com elsewhere).
#   • The repo is cloned on the instance (or the image is pulled from ECR).
#   • The OSM source file is already on the instance (e.g. on an EBS volume
#     or downloaded from S3 with `aws s3 cp`).
#
# IAM Instance Profile – minimum S3 policy required:
#   {
#     "Effect": "Allow",
#     "Action": ["s3:PutObject", "s3:ListBucket"],   // HeadBucket needs s3:ListBucket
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
echo "  S3 target    : s3://${CONVERTER_S3_BUCKET}/${CONVERTER_S3_OUTPUT_PREFIX}${CONVERTER_REGION_NAME}/<UTC-timestamp>.pb"
echo "  AWS region   : ${CONVERTER_AWS_REGION}"
echo "  Credentials  : IAM Instance Profile (no static keys needed)"
echo ""

# ── Install Docker if missing ─────────────────────────────────────────────────
# get.docker.com does not support Amazon Linux 2023, so use the distro package
# there. AL2023 also ships no `docker compose` plugin, which is why this script
# uses plain `docker build` / `docker run`.
if ! command -v docker &>/dev/null; then
  if command -v dnf &>/dev/null; then
    echo "Docker not found – installing with dnf…"
    sudo dnf install -y docker
  elif command -v yum &>/dev/null; then
    echo "Docker not found – installing with yum…"
    sudo yum install -y docker
  else
    echo "Docker not found – installing via get.docker.com…"
    curl -fsSL https://get.docker.com | sudo sh
  fi
  sudo systemctl enable --now docker
  sudo usermod -aG docker "${USER}" || true
fi

# A freshly added docker group only applies to new login shells, so fall back
# to sudo when this shell cannot reach the daemon socket yet.
DOCKER=(docker)
if ! docker info > /dev/null 2>&1; then
  if sudo docker info > /dev/null 2>&1; then
    DOCKER=(sudo docker)
  else
    echo "ERROR: Docker daemon not running." >&2
    exit 1
  fi
fi

# ── Build the image ───────────────────────────────────────────────────────────
IMAGE="map-converter:latest"
echo "Building Docker image (this takes ~2 min on first run)…"
"${DOCKER[@]}" build \
  -f "${REPO_ROOT}/map-converter/Dockerfile" \
  -t "${IMAGE}" \
  "${REPO_ROOT}"

# ── Run the converter ─────────────────────────────────────────────────────────
# No AWS keys are passed: the SDK fetches temporary credentials for the
# Instance Profile from IMDS. --network host keeps IMDSv2 reachable even when
# the instance's metadata hop limit is 1.
echo "Running converter…"
"${DOCKER[@]}" run --rm --network host \
  -e CONVERTER_REGION_NAME="${CONVERTER_REGION_NAME}" \
  -e CONVERTER_OSM_INPUT_PATH=/data/input.osm \
  -e CONVERTER_S3_BUCKET="${CONVERTER_S3_BUCKET}" \
  -e CONVERTER_S3_OUTPUT_PREFIX="${CONVERTER_S3_OUTPUT_PREFIX}" \
  -e CONVERTER_AWS_REGION="${CONVERTER_AWS_REGION}" \
  -v "$(realpath "${OSM_FILE_HOST_PATH}")":/data/input.osm:ro \
  "${IMAGE}"

echo ""
echo "✓ Conversion complete."
echo "  Output: s3://${CONVERTER_S3_BUCKET}/${CONVERTER_S3_OUTPUT_PREFIX}${CONVERTER_REGION_NAME}/<UTC-timestamp>.pb"
echo ""
echo "Verify with:"
echo "  aws s3 ls s3://${CONVERTER_S3_BUCKET}/${CONVERTER_S3_OUTPUT_PREFIX}${CONVERTER_REGION_NAME}/ --region ${CONVERTER_AWS_REGION}"
