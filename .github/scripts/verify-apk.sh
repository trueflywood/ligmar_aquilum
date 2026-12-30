#!/usr/bin/env bash
# Проверяет подпись, SHA-256 сертификата и versionName внутри APK.
# Использование: verify-apk.sh <apk> <versionName>
set -euo pipefail

apk="$1"
version="$2"
: "${BUILD_TOOLS:?}" "${EXPECTED_CERT_SHA256:?}"

fail() {
  echo "::error::$1"
  exit 1
}

[ -s "$apk" ] || fail "APK не найден: $apk"

if ! certs="$("$BUILD_TOOLS/apksigner" verify --print-certs "$apk" 2>&1)"; then
  echo "$certs"
  fail "apksigner не подтвердил подпись APK."
fi
echo "$certs"

digests="$(printf '%s\n' "$certs" | grep -v 'Source Stamp' \
  | sed -nE 's/.*certificate SHA-256 digest:[[:space:]]*([0-9a-fA-F:]+).*/\1/p' \
  | tr -d ':' | tr 'A-F' 'a-f' | sort -u || true)"
[ -n "$digests" ] || fail "В выводе apksigner нет SHA-256 сертификата."
[ "$digests" = "$EXPECTED_CERT_SHA256" ] \
  || fail "SHA-256 сертификата $digests не совпадает с ожидаемым $EXPECTED_CERT_SHA256."

badging="$("$BUILD_TOOLS/aapt2" dump badging "$apk")"
apk_version="$(printf '%s\n' "$badging" | sed -nE "s/^package:.* versionName='([^']*)'.*/\1/p")"
[ "$apk_version" = "$version" ] \
  || fail "versionName в APK '$apk_version' не совпадает с ожидаемой '$version'."

echo "Подпись и versionName $apk_version проверены."
