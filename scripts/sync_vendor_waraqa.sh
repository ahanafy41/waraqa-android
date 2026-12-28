#!/usr/bin/env bash
set -euo pipefail

UPSTREAM_REPO="https://github.com/ieasybooks/waraqa.git"
PINNED_COMMIT=2e3eff45614d9c2c0d44189faa6a71556ca032b4

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
VENDOR_DIR="${REPO_ROOT}/app/src/main/python/vendor/waraqa"
STAMP_FILE="${VENDOR_DIR}/.vendor_commit"

if [[ -f "${STAMP_FILE}" ]] \
  && [[ "$(tr -d '[:space:]' < "${STAMP_FILE}")" == "${PINNED_COMMIT}" ]] \
  && [[ -f "${VENDOR_DIR}/__init__.py" ]]; then
  echo "Vendor waraqa already synced at ${PINNED_COMMIT}"
  exit 0
fi

STAGING_DIR="$(mktemp -d)"
cleanup() {
  rm -rf "${STAGING_DIR}"
}
trap cleanup EXIT

git -C "${STAGING_DIR}" init -q
git -C "${STAGING_DIR}" remote add origin "${UPSTREAM_REPO}"
git -C "${STAGING_DIR}" fetch -q --depth 1 origin "${PINNED_COMMIT}"
git -C "${STAGING_DIR}" checkout -q FETCH_HEAD

ACTUAL_COMMIT="$(git -C "${STAGING_DIR}" rev-parse HEAD)"
if [[ "${ACTUAL_COMMIT}" != "${PINNED_COMMIT}" ]]; then
  echo "ERROR: Expected upstream commit ${PINNED_COMMIT}, got ${ACTUAL_COMMIT}" >&2
  exit 1
fi

if [[ ! -f "${STAGING_DIR}/src/waraqa/__init__.py" ]]; then
  echo "ERROR: Upstream snapshot missing src/waraqa/__init__.py" >&2
  exit 1
fi

rm -rf "${VENDOR_DIR}"
mkdir -p "${VENDOR_DIR}"
cp -R "${STAGING_DIR}/src/waraqa/." "${VENDOR_DIR}/"

for meta_file in LICENSE NOTICE; do
  if [[ -f "${STAGING_DIR}/${meta_file}" ]]; then
    cp "${STAGING_DIR}/${meta_file}" "${VENDOR_DIR}/${meta_file}"
  fi
done

printf '%s\n' "${PINNED_COMMIT}" > "${STAMP_FILE}"
echo "Synced vendor waraqa at ${PINNED_COMMIT}"
