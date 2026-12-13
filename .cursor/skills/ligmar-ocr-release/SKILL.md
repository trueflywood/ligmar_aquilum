---
name: ligmar-ocr-release
description: Ligmar Advisor OCR bug fixtures, unit recognition on every screenshot fixture, and how to hand the user a release APK. Use when fixing item-card OCR/parse, adding screenshots/items fixtures, assembleRelease, or GitHub Release for ligmar_aquilum.
---

# Ligmar Advisor: OCR fixtures and APK handoff

Repo: `trueflywood/ligmar_aquilum`. Push to `main`; no PR unless asked.

## When an OCR/parse bug is reported

1. **Fixture first.** Add or update the example under `app/src/test/resources/screenshots/items/` **before** the recognition fix lands.
2. Folder: `items/{имя}/{редкость}-{tier}[-plusN]/` (Cyrillic kebab-case; tier lowercase roman I–VIII; enchant `plusN`, omit if none). Same name can differ by rarity, tier, stats.
3. Icon files: `{имя}-{редкость}-{tier}[-plusN].png`.
4. Item **уровень** is always I–VIII: never leave UNKNOWN or print `?`.
5. Run unit recognition tests on **that** fixture, then on **all** screenshot fixtures (`./gradlew :app:testDebugUnitTest`). Do not assembleRelease/APK until green.

## When sending a build to the user

- Direct APK URL, not only the Release page:  
  `https://github.com/trueflywood/ligmar_aquilum/releases/download/vX.Y.Z/LigmarAdvisor_X.Y.Z.apk`
- Include **how many screenshot fixtures** recognition ran against (count of `items/` variant folders, not unit-test count). Also report unit-test totals if useful.

## Advice vs existing tests

When a new recommendation rule **contradicts** existing advice (old `GearAdvisorTest` / verdict cases fail, or two owner requests disagree): **stop and ask** how the advisor should behave. Do not silently rewrite old tests to match the new request, and do not ignore the new request to keep old tests green. Wait for an explicit choice, then update tests and code together.

## Related (do not skip)

- Comparison deltas like `(-209)` / `(+43)` next to stats are not for advice; strip them from parsed stat names/values.
- Signing: env `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; never commit or log values.
