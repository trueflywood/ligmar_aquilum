#!/usr/bin/env bash
# Ставит платформу и build-tools тех версий, что указаны в app/build.gradle.kts.
set -euo pipefail

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ] || [ ! -d "$sdk" ]; then
  echo "::error::На раннере нет Android SDK (ANDROID_HOME)."
  exit 1
fi

compile_sdk="$(sed -nE 's/^[[:space:]]*compileSdk[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' app/build.gradle.kts | head -n1)"
build_tools="$(sed -nE 's/^[[:space:]]*buildToolsVersion[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' app/build.gradle.kts | head -n1)"
if [ -z "$compile_sdk" ] || [ -z "$build_tools" ]; then
  echo "::error::В app/build.gradle.kts не найдены compileSdk и buildToolsVersion."
  exit 1
fi

missing=()
[ -d "$sdk/platforms/android-$compile_sdk" ] || missing+=("platforms;android-$compile_sdk")
[ -x "$sdk/build-tools/$build_tools/apksigner" ] || missing+=("build-tools;$build_tools")

if [ "${#missing[@]}" -gt 0 ]; then
  sdkmanager="$sdk/cmdline-tools/latest/bin/sdkmanager"
  if [ ! -x "$sdkmanager" ]; then
    sdkmanager="$(find "$sdk/cmdline-tools" -name sdkmanager -type f | sort -V | tail -n1)"
  fi
  if [ -z "$sdkmanager" ] || [ ! -x "$sdkmanager" ]; then
    echo "::error::Не найден sdkmanager в $sdk."
    exit 1
  fi
  { yes || true; } | "$sdkmanager" --licenses >/dev/null 2>&1 || true
  "$sdkmanager" --install "${missing[@]}"
fi

{
  echo "ANDROID_HOME=$sdk"
  echo "ANDROID_SDK_ROOT=$sdk"
  echo "BUILD_TOOLS=$sdk/build-tools/$build_tools"
} >> "${GITHUB_ENV:?}"
