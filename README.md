# Ligmar Aquilum

Kotlin Android-приложение: советы по **Ligmar Online** с опорой на базу знаний в [Aquilum](https://github.com/trueflywood/Aquilum) и (далее) нейросеть.

Фаза 1: надёжный IPC к Aquilum — `resolveContentProvider`, `ACCESS_API`, workspace, `list_notes` / `read_note` / `sync_now`, человекочитаемый текст заметок. Скриншоты через Share. Советы и LLM — следующие фазы; `aquilum-client` остаётся стендом API.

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

APK: https://github.com/trueflywood/ligmar_aquilum/releases/download/v0.1.8/LigmarAdvisor_0.1.8.apk

Скриншоты: **Поделиться / Отправить** → **Ligmar Advisor** (накапливаются). Выбор базы — в **Настройках**. Чтение: «Список Ligmar» → «Читать заметку».

## Дорожная карта

Подробный план для разработки (в т.ч. из облака): **[docs/DEVELOPMENT_PLAN.md](docs/DEVELOPMENT_PLAN.md)**.

Кратко по фазам:

0. Гигиена репо для агентов  
1. Надёжный клиент Aquilum (permission, `read_note`, workspaces, sync)  
2. Парсер карточек Ligmar Online  
3. Детерминированный советник экипировки/флаконов  
4. UX советника  
5. LLM поверх фактов из базы  
6. (Опционально) запись обратно в Aquilum  
7. Релизный контур  

Правила для агентов: [AGENTS.md](AGENTS.md).
