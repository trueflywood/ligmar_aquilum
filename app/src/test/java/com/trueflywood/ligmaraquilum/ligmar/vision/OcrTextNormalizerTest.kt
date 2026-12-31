package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTextNormalizerTest {
    @Test
    fun normalizes_mlkit_latin_garbage_from_inbox_bug() {
        val raw = """
            0 AparoĻeHHOe KonbLĻo
            85 MoLb ipenMeTa
            Maney
            Ill ypoBeHb - 3nMyeCKMÝ
            27 Mar. aTaka (+24)
            +5 MeTKOCTb
            +3 J1OBKOCTb
            +2 MHTenneKT
            ТребоВаНМА
            Mup: |
            IpegMeT
            ypoBeHb: 19
        """.trimIndent()

        val normalized = OcrTextNormalizer.normalize(raw)
        val lower = normalized.lowercase()
        assertTrue(normalized, lower.contains("драгоценное"))
        assertTrue(normalized, lower.contains("кольцо"))
        assertTrue(normalized, lower.contains("мощь"))
        assertTrue(normalized, lower.contains("предмет"))
        assertTrue(normalized, lower.contains("уровень"))
        assertTrue(normalized, lower.contains("эпическ"))
        assertTrue(normalized, lower.contains("меткость"))
        assertTrue(normalized, lower.contains("ловкость"))
        assertTrue(normalized, lower.contains("интеллект"))
        assertTrue(normalized, lower.contains("требования"))
    }

    @Test
    fun parser_reads_live_ui_layout_after_normalize() {
        val raw = """
            0 AparoĻeHHOe KonbLĻo
            85 MoLb ipenMeTa
            Maney
            Ill ypoBeHb - 3nMyeCKMÝ
            27 Mar. aTaka (+24)
            +5 MeTKOCTb [4 - 8]
            +3 J1OBKOCTb [1 - 4]
            +2 MHTenneKT [1 - 4]
            ТребоВаНМА
            Mup: I
            ypoBeHb: 19
        """.trimIndent()
        val text = OcrTextNormalizer.normalize(raw)
        val item = ItemCardTextParser().parse(text)

        assertEquals("Драгоценное кольцо", item.name)
        assertEquals(85, item.power)
        assertEquals(Slot.RING, item.slot)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertTrue(
            item.stats.any {
                it.key == "magicAttack" && it.value == 27.0 && it.bonus == null
            },
        )
        assertTrue(item.stats.any { it.key == "accuracy" && it.value == 5.0 })
        assertTrue(item.stats.any { it.key == "agility" && it.value == 3.0 })
        assertTrue(item.stats.any { it.key == "intellect" && it.value == 2.0 })
        assertEquals(19, item.requirements.level)
    }

    @Test
    fun parser_reads_clean_live_ui_lines() {
        val text = """
            Предмет
            Драгоценное кольцо
            85 Мощь предмета
            Палец
            III уровень — Эпический
            27 Маг. атака (+24)
            +5 Меткость
            [4 - 8]
            +3 Ловкость
            [1 - 4]
            +2 Интеллект
            [1 - 4]
            Требования
            Мир: I
            Уровень: 19
        """.trimIndent()
        val item = ItemCardTextParser().parse(text)
        assertEquals("Драгоценное кольцо", item.name)
        assertEquals(85, item.power)
        assertEquals("Палец", item.slotLabel)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemRank.III, item.rank)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(19, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)
    }

    @Test
    fun parser_recovers_tier_iv_rare_from_uroven_line() {
        val text = """
            Подвеска защиты
            56 Мощь предмета
            Шея
            IV уровень — Редкий
            12 Уклонение
            Требования
            Уровень: 15
        """.trimIndent()
        val item = ItemCardTextParser().parse(text)
        assertEquals("Подвеска защиты", item.name)
        assertEquals(ItemQuality.RARE, item.quality)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemRank.IV, item.rank)
        assertEquals(15, item.requirements.level)
    }

    @Test
    fun fixes_v017_inbox_ocr_bug2_artifacts() {
        // Фактический OCR с устройства после v0.1.17 (result.jpg).
        val raw = """
            Драгоценное кольцо
            85 Мощь предмета 2
            Палец
            Уровень Эпический
            27 Маг. атака (+24)
            +5 Меткость [4-8]
            +3 Ловкость п-4
            +2 Интеллект п-4
            Требования
            Мир: I
            Уровень: 19
        """.trimIndent()

        val normalized = OcrTextNormalizer.normalize(raw)
        assertFalse("spurious trailing digit", Regex("""мощь предмета\s+\d""", RegexOption.IGNORE_CASE).containsMatchIn(normalized))
        assertTrue(normalized, normalized.contains("1-4") || normalized.contains("[1-4]") || normalized.contains("[1 - 4]"))
        assertFalse(normalized, normalized.contains("п-4"))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Драгоценное кольцо", item.name)
        assertEquals(85, item.power)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertTrue(
            "agility range 1-4, got=${item.stats}",
            item.stats.any { it.key == "agility" && it.value == 3.0 && it.rangeMin == 1.0 && it.rangeMax == 4.0 },
        )
        assertTrue(
            "intellect range 1-4, got=${item.stats}",
            item.stats.any { it.key == "intellect" && it.value == 2.0 && it.rangeMin == 1.0 && it.rangeMax == 4.0 },
        )
        assertEquals(19, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)
    }

    @Test
    fun strips_spurious_digit_after_power() {
        val line = OcrTextNormalizer.normalizeLine("85 Мощь предмета 2")
        assertEquals("85 Мощь предмета", line)
    }

    @Test
    fun fixes_pe_as_one_in_ranges() {
        assertEquals(
            "+3 Ловкость [1-4]",
            OcrTextNormalizer.normalizeLine("+3 Ловкость п-4"),
        )
        assertEquals(
            "+2 Интеллект [1-4]",
            OcrTextNormalizer.normalizeLine("+2 Интеллект [п-4]"),
        )
    }

    @Test
    fun fixes_v018_inbox_ocr_bug3_sha_mir_dedupe() {
        // Фактический OCR с устройства после v0.1.18 (inbox-ocr-bug3/result.jpg).
        val raw = """
            Предмет
            Драгоценное кольцо
            85 Мощь предмета
            Палец
            Ш уровень — Эпический
            27 Маг. атака (+24)
            +5 Меткость [4-8]
            +3 Ловкость 1-4
            +2 Интеллект 1-4
            Требования
            Мир: |
            Уровень: 19
            +5 Меткость [4-8] B1
            +3 Ловкость 1-4
            +2 Интеллект 1-4
            Требования
            Мир: |
        """.trimIndent()

        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue("Ш→III: $normalized", normalized.contains("III уровень"))
        assertFalse("no Ш left: $normalized", Regex("""\bШ\b""").containsMatchIn(normalized))
        assertTrue("Мир: I: $normalized", normalized.lowercase().contains("мир: i"))
        assertFalse("no pipe world: $normalized", normalized.contains("Мир: |") || normalized.contains("мир: |"))
        assertEquals(
            "single требования",
            1,
            normalized.lines().count { it.equals("Требования", ignoreCase = true) },
        )
        assertEquals(
            "stats not duplicated",
            1,
            normalized.lines().count { it.startsWith("+5") },
        )

        val item = ItemCardTextParser().parse(normalized)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(ItemRank.I, item.requirements.world)
        assertEquals(19, item.requirements.level)
        assertEquals(85, item.power)
    }

    @Test
    fun normalizes_sha_and_pipe_world() {
        assertEquals("III уровень — Эпический", OcrTextNormalizer.normalizeLine("Ш уровень — Эпический"))
        assertEquals("Мир: I", OcrTextNormalizer.normalizeLine("Мир: |"))
    }

    @Test
    fun strips_inventory_compare_deltas() {
        assertEquals("27 Маг. атака", OcrTextNormalizer.normalizeLine("27 Маг. атака (+24)"))
        assertEquals("74 Защита", OcrTextNormalizer.normalizeLine("74 Защита (-7)"))
        // Живой OCR: дельта + хвост «|» от оверлея (не конец строки сразу после скобок).
        assertEquals("116 Защита", OcrTextNormalizer.normalizeLine("116 Защита (-209) |"))
        assertEquals("179 Сопротивление", OcrTextNormalizer.normalizeLine("179 Сопротивление (+43)"))
        assertEquals("116 Защита", OcrTextNormalizer.normalizeLine("116 Защита |"))

        val item = ItemCardTextParser().parse(
            """
            Драгоценное кольцо
            85 Мощь предмета
            Палец
            III уровень — Эпический
            27 Маг. атака (+24)
            74 Защита (-7)
            """.trimIndent().let { OcrTextNormalizer.normalize(it) },
        )
        assertTrue(item.stats.any { it.key == "magicAttack" && it.value == 27.0 && it.bonus == null })
        assertTrue(item.stats.any { it.key == "defense" && it.value == 74.0 && it.bonus == null })
        assertTrue(item.stats.none { it.bonus != null })
    }

    @Test
    fun keeps_ring_iii_regressions_green() {
        // Сводка прошлых inbox-багов кольца III — не должна ломаться от IV/socket правок.
        val raw = """
            Предмет
            Драгоценное кольцо
            85 Мощь предмета 2
            Палец
            Ш уровень — Эпический
            27 Маг. атака (+24)
            +5 Меткость [4-8]
            +3 Ловкость п-4
            +2 Интеллект п-4
            Требования
            Мир: |
            Уровень: 19
            +5 Меткость [4-8] B1
            Требования
            Мир: |
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        val item = ItemCardTextParser().parse(normalized)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(ItemRank.I, item.requirements.world)
        assertEquals(19, item.requirements.level)
        assertEquals(85, item.power)
        assertEquals("Драгоценное кольцо", item.name)
        assertEquals(0, item.gemSockets.total)
        assertFalse(normalized, normalized.contains("еек"))
        assertTrue(normalized, normalized.contains("III уровень"))
    }

    @Test
    fun fixes_armor_iv_pipe_backslash_tier() {
        assertEquals("IV уровень — Эпический", OcrTextNormalizer.normalizeLine("|\\ уровень — Эпический"))
        assertEquals("IV уровень — Эпический", OcrTextNormalizer.normalizeLine("|\\\\ уровень — Эпический"))
        assertEquals("IV", OcrTextNormalizer.normalizeLine("|\\"))
        assertEquals("IV", OcrTextNormalizer.normalizeLine("|V"))
        assertTrue(OcrTextNormalizer.looksLikeIvJunk("|\\"))
        assertTrue(OcrTextNormalizer.looksLikeIvJunk("|V"))
    }

    @Test
    fun fixes_amulet_iv_one_backslash_m_tier() {
        // Живой OCR «Амулет уклонения»: UI «IV уровень — Обычный» → `1\M уровень — Обычный`.
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("1\\M"))
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("1\\М"))
        assertTrue(OcrTextNormalizer.looksLikeIvJunk("1\\M"))
        assertTrue(OcrTextNormalizer.looksLikeIvJunk("1\\М"))
        assertEquals(
            "IV уровень — Обычный",
            OcrTextNormalizer.normalizeLine("1\\M уровень — Обычный"),
        )
        assertEquals(
            "IV уровень — Обычный",
            OcrTextNormalizer.normalizeLine("1\\М уровень — Обычный"),
        )

        val raw = """
            Амулет уклонения
            64 Мощь предмета
            Шея
            1\M уровень — Обычный
            32 Уклонение
            Требования
            мир: I
            Уровень: 23
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue("1\\M→IV: $normalized", normalized.contains("IV уровень — Обычный"))
        assertFalse("no 1\\M left: $normalized", normalized.contains("1\\M") || normalized.contains("1\\М"))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Амулет уклонения", item.name)
        assertEquals(64, item.power)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)
        assertEquals(23, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)
        assertTrue(item.stats.any { it.key == "evasion" && it.value == 32.0 })

        // Парсер сам понимает сырой мусор без нормализации.
        val fromRaw = ItemCardTextParser().parse(raw)
        assertEquals(ItemRank.IV, fromRaw.tier)
        assertEquals(ItemQuality.COMMON, fromRaw.quality)
    }

    @Test
    fun fixes_ring_iv_one_backslash_without_m_tier() {
        // Живой OCR «Драгоценное кольцо»: UI «IV уровень — Эпический» → `1\ уровень – Эпический`.
        // Без M после `\`; раньше TIER_QUALITY не матчился → quality UNKNOWN, бейдж затирал IV→III.
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("1\\"))
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("1\\\\"))
        assertTrue(OcrTextNormalizer.looksLikeIvJunk("1\\"))
        assertTrue(OcrTextNormalizer.looksLikeIvJunk("1\\\\"))
        assertTrue(OcrTextNormalizer.looksLikeGarbledRomanToken("1\\"))
        assertEquals(
            "IV уровень – Эпический",
            OcrTextNormalizer.normalizeLine("1\\ уровень – Эпический"),
        )
        assertEquals(
            "IV уровень — Эпический",
            OcrTextNormalizer.normalizeLine("1\\\\ уровень — Эпический"),
        )

        val ocr = FixtureImages.loadText(
            "screenshots/items/драгоценное-кольцо/эпический-iv/ocr.txt",
        )
        val normalized = OcrTextNormalizer.normalize(ocr)
        assertTrue("1\\→IV: $normalized", normalized.contains("IV уровень"))
        assertTrue(normalized.contains("Эпический"))
        assertFalse("no 1\\ left: $normalized", normalized.contains("1\\"))

        val item = ItemCardTextParser().parse(ocr)
        assertEquals("Драгоценное кольцо", item.name)
        assertEquals(192, item.power)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(29, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)
        assertTrue(item.stats.any { it.key == "magicAttack" && it.value == 44.0 })
        assertTrue(
            item.stats.any {
                it.key == "mana" && it.value == 40.0 && it.rangeMin == 35.0 && it.rangeMax == 90.0
            },
        )

        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue("summary IV: $summary", summary.contains("IV"))
        assertTrue("summary epic: $summary", summary.contains("Эпический"))
        assertFalse("summary not III: $summary", Regex("""\bIII\b""").containsMatchIn(summary))
        assertFalse("ocr not III: ${item.rawOcrText}", Regex("""\bIII\b""").containsMatchIn(item.rawOcrText))
    }

    @Test
    fun canonicalizes_garbled_romans_before_uroven() {
        assertEquals("II", OcrTextNormalizer.canonicalGarbledRoman("П"))
        assertEquals("II", OcrTextNormalizer.canonicalGarbledRoman("ll"))
        assertEquals("III", OcrTextNormalizer.canonicalGarbledRoman("Ш"))
        assertEquals("III", OcrTextNormalizer.canonicalGarbledRoman("lll"))
        assertEquals("III", OcrTextNormalizer.canonicalGarbledRoman("1И"))
        assertEquals("III", OcrTextNormalizer.canonicalGarbledRoman("lИ"))
        assertEquals("III", OcrTextNormalizer.canonicalGarbledRoman("IIИ"))
        assertEquals("III", OcrTextNormalizer.canonicalGarbledRoman("|I|"))
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("|V"))
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("IY"))
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("1\\"))
        assertEquals("IV", OcrTextNormalizer.canonicalGarbledRoman("l\\M"))
        assertEquals("VI", OcrTextNormalizer.canonicalGarbledRoman("Vl"))
        assertEquals("VII", OcrTextNormalizer.canonicalGarbledRoman("Vll"))
        assertEquals("VIII", OcrTextNormalizer.canonicalGarbledRoman("Vlll"))
        assertEquals("VI уровень — Редкий", OcrTextNormalizer.normalizeLine("Vl уровень — Редкий"))
        assertEquals("VII уровень — Редкий", OcrTextNormalizer.normalizeLine("Vll уровень — Редкий"))
        assertEquals("VIII уровень — Редкий", OcrTextNormalizer.normalizeLine("Vlll уровень — Редкий"))
    }

    @Test
    fun fixes_boots_iii_one_cyrillic_i_tier() {
        // Живой OCR «Волшебные башмаки»: UI «III уровень — Обычный» → `1И уровень — Обычный`.
        // Без фикса ItemRank.parse схлопывает «1И» в арабскую «1» → I.
        assertEquals("III", OcrTextNormalizer.canonicalGarbledRoman("1И"))
        assertTrue(OcrTextNormalizer.looksLikeIiiJunk("1И"))
        assertTrue(OcrTextNormalizer.looksLikeIiiJunk("lИ"))
        assertTrue(OcrTextNormalizer.looksLikeIiiJunk("|I|"))
        assertTrue(OcrTextNormalizer.looksLikeGarbledRomanToken("1И"))
        assertFalse(OcrTextNormalizer.looksLikeGarbledRomanToken("III"))
        assertEquals(
            "III уровень — Обычный",
            OcrTextNormalizer.normalizeLine("1И уровень — Обычный"),
        )
        assertEquals(
            "III уровень — Обычный",
            OcrTextNormalizer.normalizeLine("lИ уровень — Обычный"),
        )
        assertEquals(
            "III уровень — Обычный",
            OcrTextNormalizer.normalizeLine("IIИ уровень — Обычный"),
        )
        assertEquals(
            "III уровень — Обычный",
            OcrTextNormalizer.normalizeLine("|I| уровень — Обычный"),
        )
        assertFalse(
            OcrTextNormalizer.tooltipTierPrefixIsCleanRoman("1И уровень — Обычный"),
        )
        assertTrue(
            OcrTextNormalizer.tooltipTierPrefixIsCleanRoman("III уровень — Обычный"),
        )

        val raw = """
            Волшебные башмаки
            27 Мощь предмета и. | Ступни
            1И уровень — Обычный
            15 Защита
            139 Сопротивление
            ◆ Пустая ячейка
            ◆ Пустая ячейка
            Требования
            мир: I
            Уровень: 17
            Сила: 12
            Интеллект: 27
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue("1И→III: $normalized", normalized.contains("III уровень — Обычный"))
        assertFalse("no 1И left: $normalized", normalized.contains("1И"))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Волшебные башмаки", item.name)
        assertEquals(27, item.power)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)
        assertEquals(17, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)

        // Парсер сам понимает сырой мусор без нормализации (не через арабскую 1→I).
        val fromRaw = ItemCardTextParser().parse(raw)
        assertEquals(ItemRank.III, fromRaw.tier)
        assertEquals(ItemQuality.COMMON, fromRaw.quality)
    }

    @Test
    fun preserves_two_empty_sockets_and_drops_eek_junk() {
        val raw = """
            Предмет
            Легкая броня
            199 Мощь предмета
            Грудь
            |\ уровень — Эпический
            139 Защита (+58)
            214 сопротивление (+90)
            +14 Здоровье [10-30]
            -1% Получаемый физ. урон [1-1]
            +1 Скрытность [1-2]
            Пустая ячейка
            Пустая ячейка
            еек
            Требования
            мир: I
            Уровень: 21
            Сила: 25
            Ловкость: 26
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertEquals(
            "two socket lines kept",
            2,
            normalized.lines().count { it.contains("Пустая ячейка", ignoreCase = true) },
        )
        assertFalse("еек dropped: $normalized", normalized.lowercase().contains("еек"))
        assertTrue("IV fixed: $normalized", normalized.contains("IV уровень"))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Легкая броня", item.name)
        assertEquals(199, item.power)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(2, item.gemSockets.empty)
        assertEquals(2, item.gemSockets.total)
        assertEquals(21, item.requirements.level)
        assertEquals(25, item.requirements.strength)
        assertEquals(26, item.requirements.agility)
        assertEquals(ItemRank.I, item.requirements.world)
        assertTrue(item.stats.any { it.key == "defense" && it.value == 139.0 })
        assertTrue(item.stats.any { it.key == "resistance" && it.value == 214.0 })
        assertTrue(item.stats.any { it.key == "health" && it.value == 14.0 })
    }

    @Test
    fun dedupe_keeps_duplicate_empty_socket_lines() {
        val text = """
            Пустая ячейка
            Пустая ячейка
            Требования
            Мир: I
        """.trimIndent()
        val deduped = OcrTextNormalizer.dedupeLines(text)
        assertEquals(2, deduped.lines().count { it.equals("Пустая ячейка", ignoreCase = true) })
    }

    @Test
    fun fixes_pe_as_open_bracket_one_in_range() {
        // inbox-ocr-armor2: «п -2]» ← OCR от «[1-2]».
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность п -2]"),
        )
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность П-2]"),
        )
        assertEquals(
            "+3 Ловкость [1-4]",
            OcrTextNormalizer.normalizeLine("+3 Ловкость l-4]"),
        )
    }

    @Test
    fun wraps_bare_affix_range_in_brackets() {
        assertEquals(
            "-1% Получаемый физ. урон [1-1]",
            OcrTextNormalizer.normalizeLine("-1% Получаемый физ. урон 1-1"),
        )
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность 1-2"),
        )
    }

    @Test
    fun fixes_at_and_a_as_open_bracket_one_in_range() {
        // inbox-ocr-cloak: «@-7]» ← OCR от «[1-2]» (`@`≈`[1`, `7`≈`2`).
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность @-7]"),
        )
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность а-2]"),
        )
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность @ -7]"),
        )
        // п сохраняет уверенный хвост (регрессия armor2).
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность п -2]"),
        )
        assertEquals(
            "+3 Ловкость [1-4]",
            OcrTextNormalizer.normalizeLine("+3 Ловкость п-4]"),
        )
    }

    @Test
    fun fixes_numero_sign_and_single_digit_bracket_range() {
        // inbox-ocr-kulon
        assertEquals(
            "+1 Скрытность [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Скрытность № -7]"),
        )
        assertEquals(
            "+1 Ловкость [1-2]",
            OcrTextNormalizer.normalizeLine("+1 Ловкость [2]"),
        )
        assertFalse(OcrTextNormalizer.isJunkOcrLine("[5-17]"))
        assertFalse(OcrTextNormalizer.isJunkOcrLine("[34 - 81]"))
        assertTrue(OcrTextNormalizer.isJunkOcrLine("[082]"))
        assertTrue(OcrTextNormalizer.isJunkOcrLine("[82]"))
        assertFalse(OcrTextNormalizer.isJunkOcrLine("+8 Меткость [5-17]"))
        assertFalse(OcrTextNormalizer.isJunkOcrLine("+80 Защита [34 - 81] ‹"))
        assertEquals(
            "+80 Защита [34 - 81]",
            OcrTextNormalizer.normalizeLine("+80 Защита [34 - 81] ‘"),
        )
        assertEquals(
            "+80 Защита [34 - 81]",
            OcrTextNormalizer.normalizeLine("+80 Защита [34 - 81] ["),
        )
    }

    @Test
    fun strips_copyright_before_item_name() {
        assertEquals("Молот", OcrTextNormalizer.normalizeLine("© Молот"))
        assertEquals("Молот", OcrTextNormalizer.normalizeLine("® Молот"))
        assertEquals(
            "202 Мощь предмета",
            OcrTextNormalizer.normalizeLine("202 Мощь предмета &"),
        )
        assertEquals(
            "85 Мощь предмета",
            OcrTextNormalizer.normalizeLine("85 Мощь предмета йа"),
        )
        assertEquals(
            "85 Мощь предмета",
            OcrTextNormalizer.normalizeLine("85 Мощь предмета Ya"),
        )
    }

    @Test
    fun keeps_short_mech_name_and_maps_pe_tier_to_ii() {
        assertFalse("Меч must not be junk", OcrTextNormalizer.isJunkOcrLine("Меч"))
        assertFalse("меч must not be junk", OcrTextNormalizer.isJunkOcrLine("меч"))
        assertTrue(OcrTextNormalizer.isJunkOcrLine("№Мплпини‹ ©"))
        assertTrue(OcrTextNormalizer.isJunkOcrLine("еек"))
        assertEquals("II уровень — Редкий", OcrTextNormalizer.normalizeLine("П уровень — Редкий"))
        assertEquals("II", OcrTextNormalizer.normalizeLine("П"))
        assertTrue(OcrTextNormalizer.looksLikeIiJunk("П"))
        assertTrue(OcrTextNormalizer.looksLikeIiJunk("ll"))
    }

    @Test
    fun parses_mech_rare_ii_inbox_ocr() {
        // inbox-ocr-mech/result.jpg — «Меч» редкий II; OCR: имя 3 буквы, «П уровень», мусор №…‹.
        val raw = """
            Предмет
            Меч
            16 Мощь предмета &
            Оружие
            П уровень — Редкий
            48-75 Физ. атака
            1.11 удар/с
            +1 Сила [1-2]
            Пустая ячейка
            Требования
            мир: I
            Класс: Воин
            №Мплпини‹ ©
            Уровень: 8
            Сила: 20
            Ловкость: 15
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue("name kept: $normalized", normalized.lines().any { it.equals("Меч", true) })
        assertTrue("П→II: $normalized", normalized.contains("II уровень"))
        assertFalse("no П tier: $normalized", Regex("""\bП\s+уровень""").containsMatchIn(normalized))
        assertFalse("junk dropped: $normalized", normalized.contains("№") || normalized.contains("‹"))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Меч", item.name)
        assertEquals(16, item.power)
        assertEquals(ItemRank.II, item.tier)
        assertEquals(ItemQuality.RARE, item.quality)
        assertEquals("Оружие", item.slotLabel)
        assertTrue(
            "phys 48-75, got=${item.stats}",
            item.stats.any { it.key == "physicalAttack" && it.min == 48.0 && it.max == 75.0 },
        )
        assertTrue(
            "attack speed 1.11, got=${item.stats}",
            item.stats.any { it.key == "attackSpeed" && it.value == 1.11 },
        )
        assertTrue(item.stats.any { it.key == "strength" && it.value == 1.0 })
        assertEquals(1, item.gemSockets.empty)
        assertEquals(8, item.requirements.level)
        assertEquals(20, item.requirements.strength)
        assertEquals(15, item.requirements.agility)
        assertTrue(item.requirements.classes.any { it.equals("Воин", true) })
        assertEquals(ItemRank.I, item.requirements.world)

        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary, summary.startsWith("Меч") || summary.contains("Меч\n"))
        assertTrue(summary, summary.contains("II") || summary.contains("Редкий"))
        assertFalse(item.rawOcrText, item.rawOcrText.contains("П уровень"))
        assertFalse(item.rawOcrText, item.rawOcrText.contains("№Мплпини"))
        assertEquals("меч-редкий-ii.png", IconFilename.from(item))
    }

    @Test
    fun pe_tier_line_is_not_used_as_item_name() {
        val raw = """
            Предмет
            16 Мощь предмета
            Оружие
            П уровень — Редкий
            48-75 Физ. атака
        """.trimIndent()
        val item = ItemCardTextParser().parse(OcrTextNormalizer.normalize(raw))
        assertFalse(item.name?.contains("уровень") == true)
        assertEquals(ItemRank.II, item.tier)
        assertEquals(ItemQuality.RARE, item.quality)
    }

    @Test
    fun parses_molot_weapon_name_attack_and_class() {
        // inbox-ocr-molot: имя `© Молот`, атака `148-349 Физ. атака`, класс Страж.
        val raw = """
            Предмет
            © Молот
            202 Мощь предмета &
            Оружие
            IV уровень — Эпический
            148-349 Физ. атака
            0.83 удар/с
            +67 Здоровье [22 - 85]
            +9 Заметность [3-10]
            пустая ячейка
            Требования
            мир: I
            Класс: Страж
            Уровень: 26
            Сила: 35
            Ловкость: 19
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue(normalized, normalized.lines().any { it.equals("Молот", ignoreCase = true) })
        assertFalse(normalized, normalized.contains("©"))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Молот", item.name)
        assertEquals(202, item.power)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals("Оружие", item.slotLabel)
        assertTrue(
            "phys attack 148-349, got=${item.stats}",
            item.stats.any {
                it.key == "physicalAttack" && it.min == 148.0 && it.max == 349.0
            },
        )
        assertTrue(
            "attack speed 0.83 удар/с, got=${item.stats}",
            item.stats.any {
                it.key == "attackSpeed" && it.value == 0.83 &&
                    (it.unit?.contains("удар") == true)
            },
        )
        assertTrue(
            "class Страж, got=${item.requirements.classes}",
            item.requirements.classes.any { it.equals("Страж", ignoreCase = true) },
        )
        assertEquals(26, item.requirements.level)
        assertEquals(35, item.requirements.strength)

        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary, summary.startsWith("Молот") || summary.contains("Молот\n"))
        assertTrue(summary, summary.contains("Физ") || summary.contains("148"))
        assertTrue(summary, summary.contains("349"))
        assertTrue(summary, summary.contains("0.83") && summary.contains("удар"))
        assertTrue(summary, summary.contains("Страж"))
        assertEquals("молот-эпический-iv.png", IconFilename.from(item))
    }

    @Test
    fun parses_attack_speed_line() {
        val item = ItemCardTextParser().parse("0.83 удар/с")
        assertTrue(
            item.stats.any { it.key == "attackSpeed" && it.value == 0.83 },
        )
        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary, summary.contains("0.83") && summary.contains("удар/с"))
    }

    @Test
    fun parses_kulon_inbox_noise_into_summary_stats() {
        val raw = """
            Предмет
            Кулон сопротивления
            338 Мощь предмета
            Шея
            III уровень – Эпический
            37 Сопротивление
            +36 Сопротивление
            +8 Меткость [5-17]
            +1 Ловкость [2]
            +1 Скрытность № -7]
            Требования
            мир: I
            Уровень: 15
            [5-17]
            [082]
            [82]
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue(normalized, normalized.contains("+1 Ловкость [1-2]"))
        assertTrue(normalized, normalized.contains("+1 Скрытность [1-2]"))
        assertFalse(normalized, normalized.contains("№"))
        assertFalse(normalized, normalized.lines().any { it == "[082]" || it == "[82]" })

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Кулон сопротивления", item.name)
        assertEquals(338, item.power)
        assertEquals(ItemRank.III, item.tier)
        assertTrue(
            "agility in summary stats, got=${item.stats}",
            item.stats.take(6).any {
                it.key == "agility" && it.value == 1.0 && it.rangeMin == 1.0 && it.rangeMax == 2.0
            },
        )
        assertTrue(
            "stealth in summary stats, got=${item.stats}",
            item.stats.take(6).any {
                it.key == "stealth" && it.value == 1.0 && it.rangeMin == 1.0 && it.rangeMax == 2.0
            },
        )
        assertEquals(15, item.requirements.level)
        // Регрессии III/IV / @ / п
        assertEquals("III уровень — Эпический", OcrTextNormalizer.normalizeLine("Ш уровень — Эпический"))
        assertEquals("IV уровень — Эпический", OcrTextNormalizer.normalizeLine("|\\ уровень — Эпический"))
        assertEquals("+1 Скрытность [1-2]", OcrTextNormalizer.normalizeLine("+1 Скрытность @-7]"))
        assertEquals("+1 Скрытность [1-2]", OcrTextNormalizer.normalizeLine("+1 Скрытность п -2]"))
    }

    @Test
    fun parses_cloak_stealth_at_junk_into_summary_stats() {
        val raw = """
            Плащ
            229 Мощь предмета
            Плечи
            Уровень — Редкий
            45 Уклонение
            +42 Здоровье
            +73 Сопротивление [22 - 80]
            +1 Скрытность @-7]
            Требования
            мир: I
            Уровень: 17
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue(normalized, normalized.contains("+1 Скрытность [1-2]"))
        assertFalse(normalized, normalized.contains("@-7]") || normalized.contains("@-"))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Плащ", item.name)
        assertEquals(229, item.power)
        assertTrue(
            "stealth in stats, got=${item.stats}",
            item.stats.any {
                it.key == "stealth" && it.value == 1.0 && it.rangeMin == 1.0 && it.rangeMax == 2.0
            },
        )
        assertTrue(
            "stealth among summary stats",
            item.stats.take(6).any { it.key == "stealth" },
        )
        assertTrue(item.stats.any { it.key == "resistance" && it.value == 73.0 })
        assertEquals("III уровень — Эпический", OcrTextNormalizer.normalizeLine("Ш уровень — Эпический"))
        assertEquals("IV уровень — Эпический", OcrTextNormalizer.normalizeLine("|\\ уровень — Эпический"))
    }

    @Test
    fun parses_signed_percent_phys_damage_into_summary_stats() {
        // inbox-ocr-armor3: строка есть в OCR, но не попадала в ParsedItem/summary.
        val raw = """
            Предмет
            Легкая броня
            199 Мощь предмета
            Грудь
            IV уровень — Эпический
            139 Защита
            214 сопротивление
            +14 Здоровье [10-30]
            -1% Получаемый физ. урон 1-1
            +1 Скрытность [1-2]
            Пустая ячейка
            Пустая ячейка
            Требования
            мир: I
            Уровень: 21
            Сила: 25
            Ловкость: 26
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue(normalized, normalized.contains("-1% Получаемый физ. урон [1-1]"))
        assertFalse(normalized, Regex("""урон\s+1-1\s*$""", RegexOption.MULTILINE).containsMatchIn(normalized))

        val item = ItemCardTextParser().parse(normalized)
        assertTrue(
            "phys damage taken, got=${item.stats}",
            item.stats.any {
                it.key == "physicalDamageTaken" &&
                    it.value == -1.0 &&
                    it.unit == "%" &&
                    it.rangeMin == 1.0 &&
                    it.rangeMax == 1.0
            },
        )
        assertTrue(
            item.stats.any {
                it.key == "stealth" && it.value == 1.0 && it.rangeMin == 1.0 && it.rangeMax == 2.0
            },
        )
        // Summary берёт stats.take(6) — физ. урон должен быть среди распознанных статов.
        assertTrue(
            "phys damage among first summary stats",
            item.stats.take(6).any { it.key == "physicalDamageTaken" },
        )

        // III/IV регрессии
        assertEquals("III уровень — Эпический", OcrTextNormalizer.normalizeLine("Ш уровень — Эпический"))
        assertEquals("IV уровень — Эпический", OcrTextNormalizer.normalizeLine("|\\ уровень — Эпический"))
    }

    @Test
    fun fixes_quote_as_four_in_affix_range() {
        // OCR «4» → `"`: `["- 38]` ← `[4 - 38]` (кастеты, макс. урон).
        assertEquals(
            "+9 Максимальный урон [4-38]",
            OcrTextNormalizer.normalizeLine("""+9 Максимальный урон ["- 38]"""),
        )
        assertEquals(
            "+9 Максимальный урон [4-38]",
            OcrTextNormalizer.normalizeLine("""+9 Максимальный урон [" - 38]"""),
        )
        assertEquals(
            "+9 Максимальный урон [4-38]",
            OcrTextNormalizer.normalizeLine("""+9 Максимальный урон ['-38]"""),
        )
        assertEquals(
            "[4-38]",
            OcrTextNormalizer.fixNumericRanges("""["- 38]"""),
        )
    }

    @Test
    fun prefers_short_cyrillic_title_over_max_damage_affix() {
        // kastety-iv-result-wrong-name.jpg / kastety-max-damage-range-result.jpg:
        // OCR has «Кастеты» after «Предмет»; range `["- 38]` must become 4–38 (game [4 - 38]).
        val raw = """
            Предмет
            Кастеты
            199 Мощь предмета
            Оружие
            IV уровень — Эпический
            106-120 Физ. атака
            1.43 удар/с
            +57 Здоровье [22 - 85]
            +9 Максимальный урон ["- 38]
            +2 Живучесть [1 - 4]
            Пустая ячейка
            Требования
            мир: I
            Класс: Воин
            Уровень: 22
            Сила: 41
            Ловкость: 48
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue(
            "quote→4 range: $normalized",
            normalized.contains("[4-38]") || normalized.contains("[4 - 38]"),
        )
        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Кастеты", item.name)
        assertEquals(199, item.power)
        assertEquals(Slot.WEAPON, item.slot)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertTrue(item.stats.any { it.key == "physicalAttack" && it.min == 106.0 && it.max == 120.0 })
        assertTrue(item.stats.any { it.key == "attackSpeed" && it.value == 1.43 })
        assertTrue(item.stats.any { it.key == "health" && it.value == 57.0 })
        assertTrue(
            "maxDamage 9 with range 4–38, got=${item.stats}",
            item.stats.any {
                it.key == "maxDamage" && it.value == 9.0 &&
                    it.rangeMin == 4.0 && it.rangeMax == 38.0
            },
        )
        assertTrue(item.stats.any { it.key == "vitality" && it.value == 2.0 })
        assertEquals(22, item.requirements.level)
        assertEquals(listOf("Воин"), item.requirements.classes)

        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertEquals("Кастеты", summary.lines().first())
        assertEquals("кастеты-эпический-iv.png", IconFilename.from(item))
        assertFalse(summary, summary.contains("максимальный-урон", ignoreCase = true))
        assertTrue(
            "summary must show maxDamage range 4–38: $summary",
            summary.contains("Максимальный урон: +9 (4–38)"),
        )
    }

    @Test
    fun prefers_cyrillic_bag_name_over_tepcamct_junk() {
        // volshebnaya-sumka-iii-result.jpg: OCR `|| ] TEPCAMCT` затем «Волшебная сумка».
        val raw = """
            || ] TEPCAMCT
            Волшебная сумка
            27 Мощь предмета
            Пояс
            III уровень – Обычный
            38 Сопротивление
            Требования
            мир: I
            Уровень: 18
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue(
            "chrome stripped: $normalized",
            normalized.lines().none { it.trimStart().startsWith("||") },
        )
        assertTrue(
            "real name kept: $normalized",
            normalized.lines().any { it.equals("Волшебная сумка", ignoreCase = true) },
        )

        val item = ItemCardTextParser().parse(normalized)
        assertEquals("Волшебная сумка", item.name)
        assertEquals(27, item.power)
        assertEquals(Slot.BELT, item.slot)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)
        assertTrue(item.stats.any { it.key == "resistance" && it.value == 38.0 })
        assertEquals(18, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)

        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary, summary.startsWith("Волшебная сумка") || summary.contains("Волшебная сумка\n"))
        assertEquals("волшебная-сумка-обыкновенный-iii.png", IconFilename.from(item))
        assertFalse(item.rawOcrText, item.rawOcrText.contains("TEPCAMCT", ignoreCase = true))
        assertFalse(item.rawOcrText, item.rawOcrText.contains("терсамст", ignoreCase = true))
        assertFalse(item.rawOcrText, item.rawOcrText.contains("ТЕРСАМСТ", ignoreCase = true))
    }

    @Test
    fun prefers_cyrillic_name_when_latin_junk_comes_first_raw() {
        // Без нормализатора: Latin `TEPCAMCT` не должен побеждать русское имя.
        val raw = """
            || ] TEPCAMCT
            Волшебная сумка
            27 Мощь предмета
            Пояс
            III уровень — Обычный
            38 Сопротивление
        """.trimIndent()
        val item = ItemCardTextParser().parse(raw)
        assertEquals("Волшебная сумка", item.name)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)
    }

    @Test
    fun strips_pipe_bracket_chrome_before_name_token() {
        // Latin lookalikes → кириллица после среза `|| ]`.
        assertEquals("ТЕРСАМСТ", OcrTextNormalizer.normalizeLine("|| ] TEPCAMCT"))
        assertEquals("Волшебная сумка", OcrTextNormalizer.normalizeLine("|| ] Волшебная сумка"))
        assertTrue(OcrTextNormalizer.isLatinLookalikeGarbageToken("TEPCAMCT"))
        assertTrue(OcrTextNormalizer.isLatinLookalikeGarbageToken("ТЕРСАМСТ"))
        assertFalse(OcrTextNormalizer.isLatinLookalikeGarbageToken("Волшебная сумка"))
        assertFalse(OcrTextNormalizer.isLatinLookalikeGarbageToken("Меч"))
        assertTrue(
            "junk dropped from normalize",
            OcrTextNormalizer.normalize("|| ] TEPCAMCT\nВолшебная сумка")
                .lines()
                .none { it.equals("ТЕРСАМСТ", true) || it.equals("TEPCAMCT", true) },
        )
    }

    @Test
    fun fixes_armor2_stealth_range_keeps_iii_iv_regressions() {
        val raw = """
            Предмет
            Легкая броня
            199 Мощь предмета
            Грудь
            IV уровень — Эпический
            139 Защита
            214 сопротивление
            +14 Здоровье [10-30]
            -1% Получаемый физ. урон 1-1
            +1 Скрытность п -2]
            Пустая ячейка
            пустая ячейка
            Требования
            мир: I
            Уровень: 21
            Сила: 25
            Ловкость: 26
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertTrue(normalized, normalized.contains("+1 Скрытность [1-2]"))
        assertFalse(normalized, Regex("""п\s*-\s*2\]""", RegexOption.IGNORE_CASE).containsMatchIn(normalized))

        val item = ItemCardTextParser().parse(normalized)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(2, item.gemSockets.empty)
        assertTrue(
            "stealth 1 [1-2], got=${item.stats}",
            item.stats.any {
                it.key == "stealth" && it.value == 1.0 && it.rangeMin == 1.0 && it.rangeMax == 2.0
            },
        )

        // III / IV регрессии из предыдущих релизов.
        assertEquals("III уровень — Эпический", OcrTextNormalizer.normalizeLine("Ш уровень — Эпический"))
        assertEquals("IV уровень — Эпический", OcrTextNormalizer.normalizeLine("|\\ уровень — Эпический"))
        assertEquals(2, OcrTextNormalizer.dedupeLines("Пустая ячейка\nПустая ячейка").lines().size)
    }

    @Test
    fun drops_standalone_b1_roi_junk_and_restores_missing_tier() {
        assertTrue(OcrTextNormalizer.isJunkOcrLine("B1"))
        assertTrue(OcrTextNormalizer.isJunkOcrLine("В1"))
        assertFalse(OcrTextNormalizer.isJunkOcrLine("III"))
        val raw = """
            Подвеска защиты
            Уровень — Редкий
            Уровень: 15
            B1
        """.trimIndent()
        val normalized = OcrTextNormalizer.normalize(raw)
        assertFalse("B1 survived: $normalized", normalized.contains("B1") || normalized.contains("В1"))
        assertTrue(normalized.contains("Уровень: 15"))
        val restored = OcrTextNormalizer.restoreTooltipTier(
            normalized,
            com.trueflywood.ligmaraquilum.ligmar.model.ItemRank.III,
        )
        assertTrue(restored.contains("III"))
        assertTrue(restored.contains("Уровень — Редкий") || restored.contains("уровень — Редкий"))
        assertTrue(restored.contains("Уровень: 15"))
        assertEquals(
            "III уровень — Редкий",
            OcrTextNormalizer.restoreTooltipTierLine("III уровень — Редкий", "IV"),
        )
    }
}
