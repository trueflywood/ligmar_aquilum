# Ligmar Aquilum

Kotlin Android-приложение: **скриншот предмета → распознавание → совет** по **Ligmar Online**, с опорой на базу в [Aquilum](https://github.com/trueflywood/Aquilum) и детерминированный советник (далее — LLM).

Уже есть: IPC к Aquilum, Share-галерея скринов, настройки ролей/тайника, доменная модель и md-парсер (фаза 2), распознавание скрина (фаза **2b**), детерминированный советник экипировки (фаза **3**: `GearAdvisor` / stub `FlaskAdvisor`). Дальше: UX (фаза 4), LLM. `aquilum-client` остаётся стендом API.

## Требования

- Android **8.0+** (API 26)
- Aquilum с External API на том же устройстве
- В Aquilum включён **«Доступ для приложений»**
- Выдан permission `ACCESS_API`

## Сборка

Release нужен подписанный keystore через env (см. **[docs/SIGNING.md](docs/SIGNING.md)**):

```bash
export KEYSTORE_BASE64='…' KEYSTORE_PASSWORD='…' KEY_ALIAS='ligmaradvisor' KEY_PASSWORD='…'
./gradlew :app:assembleRelease
```

APK: `app/build/outputs/apk/release/app-release.apk`

Debug: `./gradlew :app:assembleDebug` (стандартный debug.keystore).

**Апгрейд:** с v0.1.37 релизы подписаны постоянным release-ключом. Если на устройстве стоит APK ≤0.1.36 (debug-подпись), **один раз удалите** приложение, затем ставьте новый APK — дальше обновления ставятся поверх без uninstall.

## Готовый APK

Последний APK: https://github.com/trueflywood/ligmar_aquilum/releases/download/v0.1.63/LigmarAdvisor_0.1.63.apk

`applicationId`: **`com.trueflywood.ligmaradvisor`** (с v0.1.33; раньше `com.trueflywood.ligmaraquilum`).

Скриншоты: **Поделиться / Отправить** или **Из галереи** → **Ligmar Advisor** → тап по превью (полный экран) → **Распознать** (crop + OCR + match Aquilum) → блок **Совет** (вердикт, почему, кому/куда). **Очистить** сбрасывает список. Выбор базы, тайника, персонажей и профилей советов — в **Настройках**.

### OCR / vision (фаза 2b)

- Вырезка иконки: эвристика цветной рамки редкости (`IconCropper`), flush к внешней границе.
- Текст: ROI слева от иконки → on-device **Tesseract `rus`** + `OcrTextNormalizer` → `ItemCardTextParser` (JVM-тесты на `ocr.txt` / `expected.json` + Latin-garbage).
- Тир I–VIII: из строки «N уровень» (в т.ч. OCR-мусор `1И`/`Ш`/`1\`/`1\M`→III/III/IV/IV); если римская в tooltip отсутствует или искажена — с белого бейджа (`IconTierBadge`: OCR + визуальные штрихи) и строка редкости восстанавливается (`III уровень — Редкий`). Хвост ROI вроде отдельной строки `B1` срезается.
- Заточка `+N`: в первую очередь из tooltip OCR; с угла иконки — только уверенный зелёный бейдж `+N` (не стрелка апгрейда / ромб сокета).
- Aquilum: после OCR — `search_notes` / `list_notes` в `Ligmar Online/Предметы/`; при match — дополнение пробелов из md (`ItemNoteParser` / `ParsedItemEnricher`); в сводке строка `Aquilum: …`.
- Фикстуры: `app/src/test/resources/screenshots/items/`, md предметов в `fixtures/ligmar/items/`.

### Советник (фаза 3)

- API: `AdviceService.evaluate(AdviceTrigger, AdviceContext)` → `List<Advice>` (`verdict`, `title`, `why`, `whomOrWhere`).
- Триггеры: `NewItem(ParsedItem)` (основной), `ForCharacter(name)` (улучшения из тайника/рюкзаков).
- Вердикты: Надеть / Оставить / Отдать X / Обменять / В тайник / Разобрать / Продать.
- NewItem: в UI только **основной** вердикт (лучшему персонажу); вторичный SWAP / multi-fit не показывается. Если вещь значимо улучшает двоих и оба проходят требования — отдать тому, у кого мощь того же слота вырастет больше.
- Правила: роль/сборка, требования, пустые ◆, IV ↔ `Библиотека/` (незакрытый чертёж → Разобрать до Продать).
- Окно роста: если не хватает только уровня и вещь лучше надетого — KEEP в рюкзак при Δ 1–2, иначе STASH. Keep-better только среди пиров с тем же req-уровнем, слотом и типом; req уровень пира обязателен (из таблицы или заметки Aquilum).
- Профили Deathwhisper (`AdviceProfiles`): веса статов + предпочтения шеи/пояса/оружия; Воин/Убийца — авто по оружию или ручная ветка; Маг/Жрец — PvE/PvP (дефолт PvE); выбор в Настройках, учитывается в скоринге.
- Фаза C: характеристики надетого / рюкзака / тайника добираются из заметок `Предметы/`. Оценка = лестница quality/rank плюс взвешенные дельты статов (вес профиля × значение × BASE/AFFIX/ENCHANT). Нет статов у пира — сравнение только по качеству и рангу. Дельты характеристик пишутся в «почему».
- Флаконы: `FlaskAdvisor` stub («Оставить»), не смешивается с экипировкой.
- Контекст: `LigmarRepository.loadAdviceContext()` (персонажи + тайник + чертежи); только чтение.
- Тесты: `GearAdvisorTest` + `AdviceProfileTest` (фикстурный `ParsedItem`, без OCR).
- Пары для будущей калибровки весов (вердикты владельца, скрин + JSON): [`advice-pairs/`](advice-pairs/). Текущий скоринг эти файлы не читает.
- Если есть пир того же типа и уровня (надето / рюкзак / тайник) и нет явного разрыва качества, в блоке «Совет» — короткая просьба сравнить вещи в игре и прислать скрин; вердикт от этого не меняется.

## Дорожная карта

Подробный план для разработки (в т.ч. из облака): **[docs/DEVELOPMENT_PLAN.md](docs/DEVELOPMENT_PLAN.md)**.

Кратко по фазам:

0. Гигиена репо для агентов  
1. Надёжный клиент Aquilum (permission, `read_note`, workspaces, sync)  
2. Парсер md-карточек Ligmar Online (контекст из Aquilum)  
2b. Распознавание предмета со скриншота (crop + OCR → `ParsedItem` + Aquilum match) — **done**  
3. Детерминированный советник (вход: распознанный предмет + база) — **done**  
4. UX советника  
5. LLM поверх фактов из базы  
6. (Опционально) запись обратно в Aquilum  
7. Релизный контур  

Правила для агентов: [AGENTS.md](AGENTS.md).
