---
name: ligmar-ocr-release
description: Ligmar Advisor OCR bugfix ritual and release APK handoff. Use when fixing item-card OCR/parse, assembleRelease, or GitHub Release for ligmar_aquilum. Fixture layout lives in ligmar-ocr-fixtures.
---

# Ligmar Advisor: OCR bug → fix → APK handoff

Repo: `trueflywood/ligmar_aquilum`. Push to `main`; no PR unless asked.

## When an OCR/parse bug is reported

1. **Fixture first.** Add or update the example under `app/src/test/resources/screenshots/items/` **before** the recognition fix lands. Layout, naming, required files, and counting → skill `ligmar-ocr-fixtures`.
2. Item **уровень** is always I–VIII: never leave UNKNOWN or print `?`.
3. Run unit recognition tests on **that** fixture, then on **all** screenshot fixtures (`./gradlew :app:testDebugUnitTest`). Do not assembleRelease/APK until green.

## When sending a build to the user

- Direct APK URL, not only the Release page:  
  `https://github.com/trueflywood/ligmar_aquilum/releases/download/vX.Y.Z/LigmarAdvisor_X.Y.Z.apk`
- Include **how many screenshot fixtures** recognition ran against (count of `items/` variant folders — see `ligmar-ocr-fixtures`). Also report unit-test totals if useful.

## Related (do not skip)

- Comparison deltas like `(-209)` / `(+43)` next to stats are not for advice; strip them from parsed stat names/values.
- Signing: env `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; never commit or log values.

Advice conflicts (new recommendation rules vs old `GearAdvisorTest`) live in skill `ligmar-gear-advice`.
