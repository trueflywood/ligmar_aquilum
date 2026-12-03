# Ligmar Aquilum

Kotlin Android-приложение: советы по **Ligmar Online** с опорой на базу знаний в [Aquilum](https://github.com/trueflywood/Aquilum) и (далее) нейросеть.

Сейчас это первый срез — тот же канал IPC, что у [aquilum-client](https://github.com/trueflywood/aquilum-client): discovery External API + `list_tools` / `search_notes` / `sync_status`. Логика советов и LLM появятся отдельно; `aquilum-client` остаётся тестовым стендом API.

## Требования

- Android **8.0+** (API 26)
- Aquilum **0.3.39+** с External API на том же устройстве

## Сборка

```bash
./gradlew :app:assembleRelease
```

APK: `app/build/outputs/apk/release/app-release.apk`

## Готовый APK

[Release v0.1.0](https://github.com/trueflywood/ligmar_aquilum/releases/tag/v0.1.0) — `LigmarAdvisor_0.1.0.apk` (debug-подпись).
