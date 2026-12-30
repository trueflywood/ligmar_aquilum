# Инструкции для ИИ-агентов: Ligmar Advisor

Kotlin Android-приложение: **скрин предмета → распознавание → совет** по **Ligmar Online**, с опорой на базу Aquilum (External API) и детерминированный советник. Приложение работает автономно: без сети и без сетевого API.

## Перед работой

1. Прочитай [docs/DEVELOPMENT_PLAN.md](docs/DEVELOPMENT_PLAN.md) — там фазы, критерии и ограничения.
2. Бери **первую фазу со статусом `todo`**. Фаза 5 (объяснение совета моделью) пропущена по решению владельца. **Фазу 2b (OCR/vision) не начинать**, пока владелец явно не скажет «делай».
3. `aquilum-client` — только стенд API; продуктовый код Ligmar пишется **здесь**.
4. База фикстур скринов предметов (`screenshots/items/`) — по [`.cursor/skills/ligmar-ocr-fixtures/SKILL.md`](.cursor/skills/ligmar-ocr-fixtures/SKILL.md) (пути, файлы, подсчёт: папки вариантов **и** кадры `full`/`full_a`/`top`/`bottom`; из любого источника, не только багфиксы).
5. Баги OCR/parse и GitHub APK-релизы — строго по [`.cursor/skills/ligmar-ocr-release/SKILL.md`](.cursor/skills/ligmar-ocr-release/SKILL.md) (сначала fixture, все screenshot fixtures, прямая ссылка на APK + оба счётчика: варианты и кадры).
6. Изменения `GearAdvisor` / правил совета — по [`.cursor/skills/ligmar-gear-advice/SKILL.md`](.cursor/skills/ligmar-gear-advice/SKILL.md). Эталон совета по предмету (`NewItem`) — заметка базы `Ligmar Online/Логика рекомендации по предмету.md` (текущее поведение приложения). Если новые правила ломают старые тесты — спросить, не править тесты молча.
7. Пары сравнений для калибровки весов — [`advice-pairs/`](advice-pairs/README.md). Калибровка весов `AdviceProfiles` — по [`.cursor/skills/ligmar-weight-calibration/SKILL.md`](.cursor/skills/ligmar-weight-calibration/SKILL.md), и только после новых сравнений или явной просьбы владельца. Приложение по-прежнему не читает пары во время совета: библиотеку к скорингу `GearAdvisor` не подключать.

## Стек и границы

- Android 8+ (API 26), Kotlin, Gradle.
- Главный поток: Share-скрин → parse item → advice; контекст персонажей/тайника — IPC Aquilum (`AquilumApi`), не выдумывать предметы.
- Фаза 2 (md-парсер карточек) ≠ распознавание скринов (фаза **2b**).
- v1 советов — детерминированные правила (идеи скилла `recommend-gear` из базы пользователя); единственный совет даёт `GearAdvisor`. Облачные модели и ключи API не подключать.
- Запись заметок в Aquilum — только фаза 6 и с подтверждения пользователя продукта.
- UI и тексты — на русском.
- Не коммитить API-ключи, `local.properties`, keystore с боевыми паролями.

## Команды

```bash
./gradlew :app:assembleDebug
./gradlew :app:test
./gradlew :app:assembleRelease
```

GitHub Actions (`.github/workflows/ci.yml`) гоняет тесты на каждый push и PR в `main` и сам выпускает релиз, когда коммит в `main` поднимает `versionName`. Версию, README и план обновляет коммит. Подробности в [docs/SIGNING.md](docs/SIGNING.md).

## Коммиты и публикация

- Коммит / push / GitHub Release — только после явной просьбы владельца репозитория.
- В описаниях не обязательна атрибуция ИИ; пиши по сути изменения.

## Документация API

- [Aquilum External API](https://github.com/trueflywood/Aquilum/blob/cursor/api-for-external-apps-8a03/docs/EXTERNAL_API.md)
