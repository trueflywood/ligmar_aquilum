#!/usr/bin/env bash
# Создаёт GitHub Release и проверяет, что прямая ссылка отдаёт тот же APK.
# Использование: publish-release.sh <apk> <versionName> <notes.md>
set -euo pipefail

apk="$1"
version="$2"
notes="$3"
: "${GITHUB_REPOSITORY:?}" "${GITHUB_SHA:?}" "${GH_TOKEN:?}"

tag="v$version"
name="LigmarAdvisor_$version.apk"
url="https://github.com/$GITHUB_REPOSITORY/releases/download/$tag/$name"

[ "$(basename "$apk")" = "$name" ] || { echo "::error::Ожидался файл $name."; exit 1; }

# Без --clobber: существующий релиз не перезаписывается.
gh release create "$tag" "$apk" \
  --repo "$GITHUB_REPOSITORY" \
  --target "$GITHUB_SHA" \
  --title "$tag" \
  --notes-file "$notes"

expected="$(sha256sum "$apk" | cut -d' ' -f1)"
downloaded="${RUNNER_TEMP:?}/downloaded.apk"
ok=false
for attempt in 1 2 3 4 5 6; do
  if curl --fail --silent --show-error --location --max-time 300 --output "$downloaded" "$url" \
      && [ "$(sha256sum "$downloaded" | cut -d' ' -f1)" = "$expected" ]; then
    ok=true
    break
  fi
  echo "Попытка $attempt: ссылка пока не отдаёт ожидаемый APK."
  sleep $((attempt * 5))
done
if [ "$ok" != true ]; then
  echo "::error::Релиз $tag создан, но ссылка $url не открывается или отдаёт другой файл."
  exit 1
fi

echo "Ссылка проверена: $url"
{
  echo "## Выпущен $tag"
  echo
  cat "$notes"
  echo
  echo "Unit-тестов пройдено: ${TEST_COUNT:-?}. Ссылка на APK открывается, скачанный файл совпадает с собранным."
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
