---
name: ligmar-ocr-release
description: Ритуал фикса OCR-багов Ligmar Advisor и handoff release APK. Использовать при фиксе OCR/parse карточек предметов, assembleRelease или GitHub Release для ligmar_aquilum. Раскладка фикстур — в ligmar-ocr-fixtures.
---

# Ligmar Advisor: OCR-баг → фикс → handoff APK

Репозиторий: `trueflywood/ligmar_aquilum`. Пуш в `main`; PR только если попросили.

## Когда сообщили об OCR/parse-баге

1. **Сначала фикстура.** Добавь или обнови пример в `app/src/test/resources/screenshots/items/` **до** фикса распознавания. Раскладка, имена, обязательные файлы и подсчёт → скилл `ligmar-ocr-fixtures`.
2. **Уровень** предмета всегда I–VIII: никогда не оставляй UNKNOWN и не пиши `?`.
3. Прогони unit-тесты распознавания на **этой** фикстуре, затем на **всех** screenshot-фикстурах (`./gradlew :app:testDebugUnitTest`). Не делай assembleRelease/APK, пока не зелёные.

## Выпуск релиза

APK собирает и публикует GitHub Actions (`.github/workflows/ci.yml`, подробности в `docs/SIGNING.md`).

1. В коммите подними `versionCode` и `versionName`, обнови `README.md` и `docs/DEVELOPMENT_PLAN.md`. Описание релиза можно положить в тело этого коммита.
2. Сделай push в `main` и дождись прогона CI (`gh run list --commit <sha>`, `gh run watch <id>`).
3. Прямую ссылку, число тестов и оба счётчика возьми из итогов прогона или из описания релиза.

Локально `assembleRelease` не собирай и `gh release create` не вызывай. Секреты подписи не читай.

## Когда отдаёшь сборку пользователю

- Прямой URL APK, не только страница Release:  
  `https://github.com/trueflywood/ligmar_aquilum/releases/download/vX.Y.Z/LigmarAdvisor_X.Y.Z.apk`
- Укажи **оба** счётчика из `ligmar-ocr-fixtures`: (1) число **папок вариантов** `items/` и (2) число **кадров распознавания** (`full` / `full_a` / … / `top` / `bottom`, без иконок). Итоги unit-тестов тоже можно сообщить, если полезно.

## Связанное (не пропускать)

- Дельты сравнения вроде `(-209)` / `(+43)` рядом со статами не для совета; срезай их из разобранных имён/значений статов.
- Подпись: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` из секретов GitHub Actions; никогда не коммить и не логируй значения.

Конфликты советов (новые правила рекомендаций vs старые `GearAdvisorTest`) — в скилле `ligmar-gear-advice`.
