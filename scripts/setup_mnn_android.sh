#!/usr/bin/env bash
set -euo pipefail

MNN_VERSION="3.6.2"
SDK_URL="https://github.com/alibaba/MNN/releases/download/${MNN_VERSION}/mnn_${MNN_VERSION}_android_armv7_armv8_cpu_opencl_vulkan.zip"
SRC_URL="https://github.com/alibaba/MNN/archive/refs/tags/${MNN_VERSION}.tar.gz"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
JNILIBS_DIR="${ROOT_DIR}/app/src/main/jniLibs/arm64-v8a"
INCLUDE_DIR="${ROOT_DIR}/app/src/main/cpp/mnn_include"

if [ -f "${JNILIBS_DIR}/libMNN.so" ] && [ -f "${INCLUDE_DIR}/MNN/Interpreter.hpp" ]; then
  echo "MNN ${MNN_VERSION} Android SDK and headers already present."
  exit 0
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR}"' EXIT

mkdir -p "${JNILIBS_DIR}" "${INCLUDE_DIR}"
echo "Downloading MNN ${MNN_VERSION} Android prebuilt binaries..."
curl -fsSL -o "${TMP_DIR}/mnn.zip" "${SDK_URL}"
unzip -q "${TMP_DIR}/mnn.zip" -d "${TMP_DIR}/sdk"
ARM64_SRC="${TMP_DIR}/sdk/mnn_${MNN_VERSION}_android_armv7_armv8_cpu_opencl_vulkan/arm64-v8a"
for lib in libMNN.so libMNN_CL.so libMNN_Vulkan.so libmnncore.so libc++_shared.so; do
  cp "${ARM64_SRC}/${lib}" "${JNILIBS_DIR}/${lib}"
done

echo "Downloading MNN ${MNN_VERSION} C++ headers..."
curl -fsSL -o "${TMP_DIR}/mnn-src.tar.gz" "${SRC_URL}"
tar -xzf "${TMP_DIR}/mnn-src.tar.gz" -C "${TMP_DIR}" "MNN-${MNN_VERSION}/include/MNN"
rm -rf "${INCLUDE_DIR}/MNN"
mv "${TMP_DIR}/MNN-${MNN_VERSION}/include/MNN" "${INCLUDE_DIR}/MNN"

echo "MNN ${MNN_VERSION} ready:"
ls -lh "${JNILIBS_DIR}"
