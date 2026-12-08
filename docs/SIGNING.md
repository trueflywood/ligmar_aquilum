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

## Локальная / CI сборка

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

## Как агенту восстановить секреты

1. В Cursor Cloud / CI должны быть bound secrets с именами выше.
2. Если секретов ещё нет — материал keystore лежит **только** в Project store у координатора (`internal/ligmar-advisor-release-keystore-secrets.md`), **не** в GitHub. Координатор биндит их в Cursor secrets; агент не коммитит значения.
3. После бинда: `assembleRelease` + GitHub Release `LigmarAdvisor_x.y.z.apk` с тегом `vX.Y.Z`.

## Проверка подписи

```bash
$ANDROID_HOME/build-tools/36.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

SHA-256 сертификата должен совпадать с отпечатком из секретов координатора (не debug).
