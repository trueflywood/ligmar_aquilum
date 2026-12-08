# Ligmar Aquilum

Kotlin Android-приложение: **скриншот предмета → распознавание → совет** по **Ligmar Online**, с опорой на базу в [Aquilum](https://github.com/trueflywood/Aquilum) и детерминированный советник (далее — LLM).

Уже есть: IPC к Aquilum, Share-галерея скринов, настройки ролей/тайника, доменная модель и md-парсер карточек (фаза 2), распознавание скрина (фаза **2b** done: crop + OCR → `ParsedItem` + сопоставление с заметками `Предметы/`). Дальше: советник, UX, LLM. `aquilum-client` остаётся стендом API.

## Требования

- Android **8.0+** (API 26)
- Aquilum с External API на том же устройстве
- В Aquilum включён **«Доступ для приложений»**
- Выдан permission `ACCESS_API`

## Сборка

```bash
./gradlew :app:assembleRelease
```

APK: `app/build/outputs/apk/release/app-release.apk`

## Готовый APK

Последний APK: https://github.com/trueflywood/ligmar_aquilum/releases/download/v0.1.35/LigmarAdvisor_0.1.35.apk

`applicationId`: **`com.trueflywood.ligmaradvisor`** (с v0.1.33; раньше `com.trueflywood.ligmaraquilum`).

Скриншоты: **Поделиться / Отправить** или **Из галереи** → **Ligmar Advisor** → тап по превью (полный экран) → **Распознать** (crop иконки + OCR + match Aquilum по имени). **Очистить** сбрасывает список. Выбор базы и ролей — в **Настройках**.

### OCR / vision (фаза 2b)

- Вырезка иконки: эвристика цветной рамки редкости (`IconCropper`), flush к внешней границе.
- Текст: ROI слева от иконки → on-device **Tesseract `rus`** + `OcrTextNormalizer` → `ItemCardTextParser` (JVM-тесты на `ocr.txt` / `expected.json` + Latin-garbage).
- Заточка `+N`: в первую очередь из tooltip OCR; с угла иконки — только уверенный зелёный бейдж `+N` (не стрелка апгрейда / ромб сокета).
- Aquilum: после OCR — `search_notes` / `list_notes` в `Ligmar Online/Предметы/`; при match — дополнение пробелов из md (`ItemNoteParser` / `ParsedItemEnricher`); в сводке строка `Aquilum: …`.
- Фикстуры: `app/src/test/resources/screenshots/items/`, md предметов в `fixtures/ligmar/items/`.

## Дорожная карта

Подробный план для разработки (в т.ч. из облака): **[docs/DEVELOPMENT_PLAN.md](docs/DEVELOPMENT_PLAN.md)**.

Кратко по фазам:

0. Гигиена репо для агентов  
1. Надёжный клиент Aquilum (permission, `read_note`, workspaces, sync)  
2. Парсер md-карточек Ligmar Online (контекст из Aquilum)  
2b. Распознавание предмета со скриншота (crop + OCR → `ParsedItem` + Aquilum match) — **done**  
3. Детерминированный советник (вход: распознанный предмет + база)  
4. UX советника  
5. LLM поверх фактов из базы  
6. (Опционально) запись обратно в Aquilum  
7. Релизный контур  

Правила для агентов: [AGENTS.md](AGENTS.md).
