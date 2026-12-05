# Фикстуры скриншотов предметов (фаза 2b)

Обезличенные кадры UI Ligmar Online для тестов OCR/vision → `ParsedItem`.

## Формат

| Файл | Назначение |
| --- | --- |
| `<id>_top.jpg` / `<id>_bottom.jpg` | Кадры одного tooltip при скролле (верх / низ) |
| `<id>.icon.png` | Квадратный crop иконки предмета (рамка качества, без кнопок) |
| `<id>.expected.json` | Эталон: имя, статы, требования, `icon.file` + `icon.bbox` |

Полный предмет = **склейка** top+bottom по вертикали, если tooltip не уместился в один кадр.

`icon.bbox` — координаты crop в пикселях исходного кадра (`source`): `{ x, y, width, height }`.

## Набор

- **magic_pants** — «Волшебные брюки» (Ноги, IV Эпический, мощь 196).
  - Иконка: `magic_pants.icon.png` из `magic_pants_top.jpg`, bbox `(685, 117, 190×190)`.
