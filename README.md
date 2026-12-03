# Ligmar Aquilum

Kotlin Android-приложение: советы по **Ligmar Online** с опорой на базу знаний в [Aquilum](https://github.com/trueflywood/Aquilum) и (далее) нейросеть.

Сейчас это первый срез — тот же канал IPC, что у [aquilum-client](https://github.com/trueflywood/aquilum-client): `resolveContentProvider` + `ACCESS_API` + `list_tools` / `search_notes` / `sync_status`. Логика советов и LLM появятся отдельно; `aquilum-client` остаётся тестовым стендом API.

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

[Release v0.1.4](https://github.com/trueflywood/ligmar_aquilum/releases/tag/v0.1.4) — `LigmarAdvisor_0.1.4.apk` (debug-подпись).

Скриншоты: **Поделиться / Отправить** → **Ligmar Advisor**. Можно несколько подряд или пачкой — они накапливаются и хранятся в приложении.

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
