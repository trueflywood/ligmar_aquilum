---
name: ligmar-ocr-fixtures
description: Ligmar Advisor screenshot fixture library under screenshots/items. Use when adding or updating item-card fixtures from any source (chat, another agent, bulk import), not only OCR bugfixes.
---

# Ligmar Advisor: screenshot fixture library

Repo: `trueflywood/ligmar_aquilum`. Root: `app/src/test/resources/screenshots/items/`.

## When

Add or update fixtures whenever a new item-card example arrives — from chat, another agent, bulk import, or a regression case. This skill covers the **library layout**, not the OCR bug→fix→APK ritual.

- OCR/parse bugfix + release APK → skill `ligmar-ocr-release` (fixture first, then recognition tests, then APK).
- Gear advice / `GearAdvisor` rules → skill `ligmar-gear-advice`.

Do **not** assemble or ship an APK from this skill alone.

## Path layout

One **variant** = one folder (same item name ≠ same fixture):

```
items/{имя}/{редкость}-{tier}[-plusN]/
```

| Segment | Rule |
| --- | --- |
| `{имя}` | Cyrillic kebab-case, lowercase (`волшебный-капюшон`, `легкая-броня`) |
| `{редкость}` | Prefer `обыкновенный` / `редкий` / `эпический`. UI may show «Обычный»; some existing folders use `обычный` — keep that name if the folder already exists |
| `{tier}` | Lowercase roman `i`–`viii` |
| `[-plusN]` | Enchant only; omit if none (`plus2`, `plus3`) |

Examples: `волшебный-капюшон/редкий-ii-plus2/`, `волшебные-брюки/эпический-iv/`, `флакон-здоровья/обыкновенный-iii/`.

### ё / е

Match **existing** item folder names. Current library uses `е`, not `ё` (`легкая-броня`, `тяжелая-броня`, `легкое-наголовье`). Do not invent a new spelling next to an existing one.

### One folder per variant

Same display name with different rarity, tier, enchant, or stats = **separate** variant folders. Example: `волшебные-брюки/эпический-iii` and `волшебные-брюки/эпический-iv` are two fixtures.

## Required files

| File | Must contain |
| --- | --- |
| Screenshot frame(s) | At least one of: `full.jpg` (single frame); `full_a.jpg`/`full_b.jpg` (duplicates of the same variant — do not overwrite an existing `full.jpg`); or `top.jpg`+`bottom.jpg` (scroll; stitch vertically) |
| `{имя}-{редкость}-{tier}[-plusN].png` | Icon crop flush to the rarity frame (no outer padding, no action buttons) |
| `expected.json` | Ground truth for recognition (see shape below) |
| `ocr.txt` | Synthetic/canonical tooltip text for JVM `ItemCardTextParser` tests (not raw ML Kit output) |

Item **уровень**/tier is always I–VIII: never leave UNKNOWN or `?`.

## `expected.json` shape (from real fixtures)

Top-level:

- `id` — path relative to `items/` (`легкая-броня/обычный-iv`)
- `phase` — `"2b"`
- `singleFrame` — `true` when one full frame (omit or false for top+bottom)
- `note` — short human note
- `frames[]` — `{ file, role, covers[, duplicate] }` (`role`: `full` / `top` / `bottom`)
- `icon` — `{ file, source, bbox: {x,y,width,height}[, tierBadge, enchantBadge, note] }`
- `expected` — parsed card fields

Gear example (`волшебный-капюшон/редкий-ii-plus2`):

```json
{
  "id": "волшебный-капюшон/редкий-ii-plus2",
  "phase": "2b",
  "singleFrame": true,
  "frames": [{ "file": "full.jpg", "role": "full", "covers": ["header", "power", "slot", "tier", "stats", "requirements"] }],
  "icon": {
    "file": "волшебный-капюшон-редкий-ii-plus2.png",
    "source": "full.jpg",
    "bbox": { "x": 689, "y": 137, "width": 172, "height": 194 },
    "tierBadge": "II",
    "enchantBadge": "+2"
  },
  "expected": {
    "name": "Волшебный капюшон",
    "power": 51,
    "slot": "Голова",
    "tier": "II",
    "quality": "Редкий",
    "enchant": 2,
    "stats": {
      "mana": { "value": 22 },
      "health": { "value": 20, "fromEnchant": true },
      "defense": { "value": 7, "range": [4, 8] },
      "evasion": { "value": 4, "range": [3, 6] }
    },
    "requirements": { "world": "I", "level": 7, "strength": 9, "intellect": 20 }
  }
}
```

Scroll / multi-stat gear (`волшебные-брюки/эпический-iv`): `frames` use `top.jpg`+`bottom.jpg`; stats may include `bonus` and `range`; `gemSockets` when present.

Potion example (`флакон-здоровья/эпический-ii`): `expected.kind` = `"potion"`; `effect` / `activation` / powder in `requirements` instead of gear stats.

Inventory chrome / compare deltas (e.g. `легкая-броня/обычный-iv`): optional `expected.ui` (`context`, `primaryAction`, `chrome`, `compareDeltas`). Strip `(±N)` compare tails from parsed stat labels in recognition code — they are not advice inputs.

## How to count fixtures

Count **variant folders** (directories under `items/{имя}/` that contain `expected.json`), not item-name folders and not Gradle unit-test totals.

```bash
find app/src/test/resources/screenshots/items -mindepth 2 -maxdepth 2 -type d | wc -l
# or: folders with expected.json — same as FixtureImages.listVariantDirs()
```

## After adding

1. Run unit recognition tests for the new/changed fixture, then the full suite: `./gradlew :app:testDebugUnitTest`.
2. Keep green before any recognition fix lands on top of the fixture.
3. Do not ship APK from this skill; handoff is `ligmar-ocr-release`.

Canonical catalog notes also live in `app/src/test/resources/screenshots/items/README.md` — update that list when adding notable variants.
