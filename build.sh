#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_DIR="${ANDROID_SDK_ROOT:-/opt/android-sdk}"
BUILD_TOOLS="${SDK_DIR}/build-tools/35.0.0"
ANDROID_JAR="${SDK_DIR}/platforms/android-34/android.jar"

AAPT2="${BUILD_TOOLS}/aapt2"
D8="${BUILD_TOOLS}/d8"
ZIPALIGN="${BUILD_TOOLS}/zipalign"
APKSIGNER="${BUILD_TOOLS}/apksigner"

OUT_DIR="${ROOT_DIR}/build"
RES_ZIP="${OUT_DIR}/res.zip"
GEN_DIR="${OUT_DIR}/gen"
OBJ_DIR="${OUT_DIR}/obj"
DEX_DIR="${OUT_DIR}/dex"
UNALIGNED_APK="${OUT_DIR}/app-unaligned.apk"
ALIGNED_APK="${OUT_DIR}/app-aligned.apk"
DIST_DIR="${ROOT_DIR}/dist"
FINAL_APK="${DIST_DIR}/MosaedAlRemote-TV-v1.8.0.apk"
KEYSTORE="${ROOT_DIR}/debug-voiceremote.jks"

rm -rf "${OUT_DIR}"
mkdir -p "${OUT_DIR}" "${GEN_DIR}" "${OBJ_DIR}" "${DEX_DIR}" "${DIST_DIR}"

echo "[1/5] Compiling resources with aapt2..."
"${AAPT2}" compile --dir "${ROOT_DIR}/res" -o "${RES_ZIP}"

echo "[2/5] Linking APK and generating R.java..."
"${AAPT2}" link \
  -I "${ANDROID_JAR}" \
  --manifest "${ROOT_DIR}/AndroidManifest.xml" \
  --custom-package com.shaigoog.voiceremote \
  --java "${GEN_DIR}" \
  --min-sdk-version 24 \
  --target-sdk-version 34 \
  --version-code 18 \
  --version-name 1.8.0 \
  --auto-add-overlay \
  -o "${UNALIGNED_APK}" \
  "${RES_ZIP}"

echo "[3/5] Compiling Java sources..."
mapfile -t JAVA_FILES < <(find "${ROOT_DIR}/src" "${GEN_DIR}" -name '*.java' | sort)
javac \
  --release 11 \
  -encoding UTF-8 \
  -Xlint:unchecked \
  -Xlint:deprecation \
  -classpath "${ANDROID_JAR}" \
  -d "${OBJ_DIR}" \
  "${JAVA_FILES[@]}"

echo "[4/5] Dexing bytecode with d8..."
mapfile -t CLASS_FILES < <(find "${OBJ_DIR}" -name '*.class' | sort)
"${D8}" \
  --min-api 24 \
  --lib "${ANDROID_JAR}" \
  --output "${DEX_DIR}" \
  "${CLASS_FILES[@]}"

(cd "${DEX_DIR}" && zip -q "${UNALIGNED_APK}" classes*.dex)

echo "[5/5] Aligning and signing APK..."
"${ZIPALIGN}" -p -f 4 "${UNALIGNED_APK}" "${ALIGNED_APK}"

if [[ ! -f "${KEYSTORE}" ]]; then
  keytool -genkeypair \
    -keystore "${KEYSTORE}" \
    -storepass android \
    -keypass android \
    -alias voiceremote \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=Shaigoog VoiceRemote, OU=Mobile, O=Shaigoog, C=SD" >/dev/null 2>&1
fi

"${APKSIGNER}" sign \
  --ks "${KEYSTORE}" \
  --ks-key-alias voiceremote \
  --ks-pass pass:android \
  --key-pass pass:android \
  --out "${FINAL_APK}" \
  "${ALIGNED_APK}"

"${APKSIGNER}" verify --print-certs "${FINAL_APK}"
echo "Built signed APK: ${FINAL_APK}"
