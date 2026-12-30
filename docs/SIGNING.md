# Подпись release APK (Ligmar Advisor)

Release-сборки подписываются **отдельным** keystore приложения (`com.trueflywood.ligmaradvisor`), не `debug.keystore`. Без одинаковой подписи Android не даст обновить APK поверх установленного — только удаление + чистая установка.

## Секреты (никогда не коммитить)

| Переменная | Назначение |
| --- | --- |
| `KEYSTORE_BASE64` | PKCS12 keystore, целиком в Base64 (одна строка) |
| `KEYSTORE_PASSWORD` | пароль хранилища |
| `KEY_ALIAS` | alias ключа (ожидается `ligmaradvisor`) |
| `KEY_PASSWORD` | пароль ключа (для PKCS12 = `KEYSTORE_PASSWORD`) |

Опционально вместо base64: `KEYSTORE_FILE=/abs/path/to/ligmar-advisor-release.keystore`.

Файл keystore, пароли и base64 **не** класть в git. `local.properties`, `*.jks`, `*.keystore` — в `.gitignore`.

## Выпуск через GitHub Actions

Релизы выпускает workflow [`.github/workflows/ci.yml`](../.github/workflows/ci.yml). Четыре секрета из таблицы выше хранятся в секретах GitHub Actions репозитория. Агенту для выпуска они не нужны.

**Что остаётся в коммите** (CI сам ничего в репозитории не меняет):

1. Поднять `versionCode` и `versionName` в `app/build.gradle.kts`.
2. В `README.md` обновить ссылку «Последний APK» и добавить строку `- **vX.Y.Z** — …` в «Последние изменения».
3. В `docs/DEVELOPMENT_PLAN.md` обновить текущую версию в фазе 7 и добавить строку в журнал прогресса.
4. По желанию написать описание релиза в теле коммита, который поднимает версию.
5. Сделать push в `main`, дождаться прогона CI и взять оттуда прямую ссылку, число тестов и оба счётчика фикстур.

**Что делает CI:**

1. На каждый push и pull request в `main` запускает `:app:testDebugUnitTest` и проверяет, что выполнились тесты по всем screenshot-фикстурам.
2. Релиз собирается только после зелёных тестов и только если push в `main` поднял `versionName`, а тега `vX.Y.Z` ещё нет.
3. Декодирует keystore во временный файл вне рабочей копии, передаёт его Gradle через `KEYSTORE_FILE`, собирает `:app:assembleRelease` и удаляет keystore.
4. Проверяет `apksigner verify --print-certs`, SHA-256 сертификата и `versionName` внутри APK.
5. Считает папки вариантов и кадры фикстур, создаёт GitHub Release `vX.Y.Z` с файлом `LigmarAdvisor_X.Y.Z.apk`.
6. Скачивает APK по прямой ссылке и сверяет его с собранным.

Описание релиза берётся из тела коммита с новой версией. Если тела нет, используется строка этой версии из «Последних изменений» в `README.md`, затем из журнала плана, затем заголовок коммита. Ссылку, счётчики и отпечаток подписи CI дописывает сам.

Если выпуск упал до создания релиза, устраните причину и перезапустите тот же прогон (`gh run rerun <id>`). Следующий push без подъёма версии релиз не запустит. Правки `.github/workflows/` лучше отправлять отдельно от подъёма версии: токену GitHub Actions может не хватить прав поставить тег на такой коммит.

### Проверка секретов без релиза

Задание «Проверка подписи» в том же workflow собирает и проверяет APK теми же скриптами, но не создаёт тег и GitHub Release и не публикует APK. Если секрет отсутствует или не подходит, в ошибке названо его имя.

Запуск: кнопка **Run workflow** у workflow `CI` на вкладке Actions (ветка `main`) или push в `main` с меткой `[check-signing]` в сообщении последнего коммита. Обычные push эту проверку не запускают.

## Локальная сборка

```bash
# из Cursor secrets / CI env
export KEYSTORE_BASE64='…'
export KEYSTORE_PASSWORD='…'
export KEY_ALIAS='ligmaradvisor'
export KEY_PASSWORD="$KEYSTORE_PASSWORD"

./gradlew :app:assembleRelease
```

Gradle декодирует `KEYSTORE_BASE64` в `build/ligmar-release.keystore` и подключает `signingConfigs.release`. Если переменные не заданы, `assembleRelease` падает с явной ошибкой (fallback на debug **запрещён**).

Debug-сборки по-прежнему используют стандартный `~/.android/debug.keystore`.

## Первый апгрейд с debug-подписанных APK

До v0.1.37 релизы на GitHub были подписаны **debug**-ключом. Первая установка APK с правильной release-подписью поверх такой сборки **не пройдёт** — Android отклонит из‑за смены сертификата.

1. Один раз удалить установленный Ligmar Advisor (debug-signed).
2. Поставить `LigmarAdvisor_0.1.37+`.apk.
3. Дальше обновления с тем же release-keystore ставятся поверх без удаления.

## Если секреты нужно восстановить

1. Для выпуска через CI секреты с именами выше заданы в GitHub Actions. Агент их не читает.
2. Резервная копия материала keystore лежит в Project store у координатора (`internal/ligmar-advisor-release-keystore-secrets.md`). В git и в логи значения не попадают.
3. Для ручной локальной сборки координатор подключает их как Cursor secrets.

## Проверка подписи

```bash
$ANDROID_HOME/build-tools/36.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

SHA-256 сертификата должен совпадать с `a67578422773175ab5a55bde592b1116260e59ace8c485410cbaa006acd96f0a` (не debug). Тот же отпечаток записан в `.github/workflows/ci.yml`.
