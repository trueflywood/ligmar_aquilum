# Инструкции для ИИ-агентов: Ligmar Advisor

Kotlin Android-приложение: советы по **Ligmar Online** через базу в Aquilum (External API) и позже LLM.

## Перед работой

1. Прочитай [docs/DEVELOPMENT_PLAN.md](docs/DEVELOPMENT_PLAN.md) — там фазы, критерии и ограничения.
2. Бери **первую фазу со статусом `todo`**, не прыгай к LLM до парсера и советника.
3. `aquilum-client` — только стенд API; продуктовый код Ligmar пишется **здесь**.

## Стек и границы

- Android 8+ (API 26), Kotlin, Gradle.
- Данные инвентаря/сборок — только IPC Aquilum (`AquilumApi`), не выдумывать предметы.
- v1 советов — детерминированные правила (идеи скилла `recommend-gear` из базы пользователя); LLM не подменяет факты.
- Запись заметок в Aquilum — только фаза 6 и с подтверждения пользователя продукта.
- UI и тексты — на русском.
- Не коммитить API-ключи, `local.properties`, keystore с боевыми паролями.

## Команды

```bash
./gradlew :app:assembleDebug
./gradlew :app:test
./gradlew :app:assembleRelease
```

## Коммиты и публикация

- Коммит / push / GitHub Release — только после явной просьбы владельца репозитория.
- В описаниях не обязательна атрибуция ИИ; пиши по сути изменения.

## Документация API

- [Aquilum External API](https://github.com/trueflywood/Aquilum/blob/cursor/api-for-external-apps-8a03/docs/EXTERNAL_API.md)
