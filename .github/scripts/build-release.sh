#!/usr/bin/env bash
# Собирает подписанный release APK. Значения секретов и содержимое keystore не выводятся.
set +x
set -euo pipefail

: "${EXPECTED_CERT_SHA256:?}"
keystore_dir="${RUNNER_TEMP:?}/ligmar-signing"
keystore="$keystore_dir/release.keystore"

fail() {
  echo "::error::$1"
  exit 1
}

cleanup() {
  rm -rf "${keystore_dir:?}"
}
trap cleanup EXIT

missing=""
for name in KEYSTORE_BASE64 KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD; do
  if [ -z "${!name:-}" ]; then
    missing="$missing $name"
  fi
done
[ -z "$missing" ] || fail "Не заданы секреты репозитория:$missing"

umask 077
mkdir -p "$keystore_dir"
if ! printf '%s' "$KEYSTORE_BASE64" | tr -d '[:space:]' | base64 --decode > "$keystore" 2>/dev/null; then
  fail "KEYSTORE_BASE64 не удалось декодировать как Base64."
fi
[ -s "$keystore" ] || fail "KEYSTORE_BASE64 пуст после декодирования."
unset KEYSTORE_BASE64

if ! keytool -list -keystore "$keystore" -storepass:env KEYSTORE_PASSWORD >/dev/null 2>&1; then
  fail "Keystore не открывается: проверьте KEYSTORE_BASE64 и KEYSTORE_PASSWORD."
fi
if ! cert="$(keytool -exportcert -keystore "$keystore" -storepass:env KEYSTORE_PASSWORD \
      -alias "$KEY_ALIAS" 2>/dev/null | sha256sum | cut -d' ' -f1)"; then
  fail "В keystore нет ключа с alias из KEY_ALIAS."
fi
[ "$cert" = "$EXPECTED_CERT_SHA256" ] || fail "Сертификат в keystore не совпадает с ожидаемым SHA-256."

export KEYSTORE_FILE="$keystore"
umask 022
if ! ./gradlew --no-daemon --console=plain :app:assembleRelease; then
  fail "Сборка :app:assembleRelease не удалась. Если ошибка связана с подписью, проверьте секреты подписи."
fi
