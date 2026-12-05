# Фикстуры скриншотов предметов (фаза 2b)

Обезличенные кадры UI Ligmar Online для тестов OCR/vision → `ParsedItem`.

## Формат

| Файл | Назначение |
| --- | --- |
| `<id>.jpg` | Один кадр tooltip без скролла (`singleFrame: true`) |
| `<id>_top.jpg` / `<id>_bottom.jpg` | Кадры одного tooltip при скролле (верх / низ) |
| `<id>.icon.png` | Crop иконки предмета ровно по рамке качества (без полей снаружи, без кнопок) |
| `<id>.expected.json` | Эталон: имя, статы, требования, `icon.file` + `icon.bbox` |

Если tooltip не уместился в один кадр — полный предмет = **склейка** top+bottom по вертикали.  
Если уместился — один файл `<id>.jpg` и флаг `singleFrame: true` в expected.

`icon.bbox` — координаты crop в пикселях исходного кадра (`source`): `{ x, y, width, height }`.  
Заточка: поле `expected.enchant` и бейдж на иконке (`icon.enchantBadge`); зелёные статы помечаются `fromEnchant: true`.

## Набор

- **magic_pants** — «Волшебные брюки» (Ноги, IV Эпический, мощь 196); два кадра (скролл).
  - Иконка: `magic_pants.icon.png` из `magic_pants_top.jpg`, bbox `(696, 117, 168×190)` — ровно по фиолетовой рамке.
- **magic_hood** — «Волшебный капюшон» (Голова, II Редкий, мощь 51, заточка +2); `singleFrame`.
  - Иконка: `magic_hood.icon.png` из `magic_hood.jpg`, bbox `(689, 137, 172×194)` — ровно по синей рамке; на иконке II и +2.
