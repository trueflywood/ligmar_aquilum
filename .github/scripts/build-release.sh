#!/usr/bin/env bash
# Собирает подписанный release APK. Значения секретов и содержимое keystore не выводятся.
set +x
set -euo pipefail

: "${EXPECTED_CERT_SHA256:?}"
scripts="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
keystore_dir="${RUNNER_TEMP:?}/ligmar-signing"
keystore="$keystore_dir/release.keystore"

fail() {
  echo "::error::$1"
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    echo "**Ошибка:** $1" >> "$GITHUB_STEP_SUMMARY"
  fi
  exit 1
}

# Подсказка о пробелах или переводе строки по краям значения.
edge_hint() {
  local value="${!1}"
  if [[ "$value" =~ ^[[:space:]] || "$value" =~ [[:space:]]$ ]]; then
    echo " В начале или в конце $1 есть пробел или перевод строки."
  fi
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
  fail "KEYSTORE_BASE64 не подходит: значение не декодируется как Base64. $(python3 "$scripts/explain_base64.py")"
fi
[ -s "$keystore" ] || fail "KEYSTORE_BASE64 не подходит: после декодирования файл пуст."
unset KEYSTORE_BASE64

status="$(java "$scripts/CheckKeystore.java" "$keystore" "$EXPECTED_CERT_SHA256" 2>/dev/null || true)"
case "$status" in
  OK) echo "Все четыре секрета подписи подходят, сертификат совпадает." ;;
  BAD_KEYSTORE)
    fail "KEYSTORE_BASE64 не подходит: Base64 декодирован, но это не читаемый keystore. $(python3 "$scripts/explain_base64.py" "$keystore")" ;;
  BAD_STORE_PASSWORD)
    fail "KEYSTORE_PASSWORD не подходит: keystore не открывается с этим паролем.$(edge_hint KEYSTORE_PASSWORD)" ;;
  BAD_ALIAS)
    fail "KEY_ALIAS не подходит: в keystore нет ключа с таким alias.$(edge_hint KEY_ALIAS)" ;;
  NOT_A_KEY)
    fail "KEY_ALIAS не подходит: под этим alias в keystore нет закрытого ключа с сертификатом." ;;
  BAD_KEY_PASSWORD)
    fail "KEY_PASSWORD не подходит: ключ не открывается с этим паролем.$(edge_hint KEY_PASSWORD)" ;;
  BAD_CERT)
    fail "KEYSTORE_BASE64 или KEY_ALIAS не подходит: SHA-256 сертификата не совпадает с ожидаемым." ;;
  *)
    fail "Не удалось проверить keystore." ;;
esac

export KEYSTORE_FILE="$keystore"
umask 022
if ! ./gradlew --no-daemon --console=plain :app:assembleRelease; then
  fail "Секреты подписи прошли проверку, но сборка :app:assembleRelease не удалась."
fi
