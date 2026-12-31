package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ItemCardTextParserTest {
    @Test
    fun scores_parsed_item_against_all_expected_json() {
        val parser = ItemCardTextParser()
        val variants = FixtureImages.listVariantDirs()
        var pass = 0
        val failures = ArrayList<String>()

        for (variant in variants) {
            val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
            val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")
            // «Уровень — Редкий» без римской: тир с бейджа, как в ScreenshotItemParser.
            val prefixMissing = OcrTextNormalizer.tooltipTierPrefix(ocr).isEmpty() &&
                !OcrTextNormalizer.tooltipTierPrefixIsCleanRoman(ocr)
            val badge = expected.optJSONObject("icon")?.optString("tierBadge").orEmpty()
            val knownTier = if (prefixMissing) ItemRank.parse(badge) else ItemRank.UNKNOWN
            val parsed = parser.parse(ocr, knownTier = knownTier)
            val score = scoreAgainstExpected(parsed, expected.getJSONObject("expected"))
            if (score.ok) {
                pass++
            } else {
                failures += "$variant: ${score.detail}"
            }
        }

        val rate = pass.toFloat() / variants.size
        assertTrue(
            "OCR parse pass $pass/${variants.size}. Failures:\n" + failures.joinToString("\n"),
            failures.isEmpty() && rate >= 0.85f,
        )
    }

    @Test
    fun light_armor_common_iv_strips_compare_deltas_and_overlay_pipe() {
        // Live dump: «Защита (-209) |: 116» — дельта vs надетое + хвост «|».
        val ocr = FixtureImages.loadText(
            "screenshots/items/легкая-броня/обычный-iv/ocr.txt",
        )
        assertTrue("fixture must contain live delta", ocr.contains("(-209)"))
        assertTrue("fixture must contain live delta", ocr.contains("(+43)"))

        val item = ItemCardTextParser().parse(ocr)
        assertEquals("Легкая броня", item.name)
        assertEquals(64, item.power)
        assertEquals(Slot.ARMOR, item.slot)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)

        val defense = item.stats.single { it.key == "defense" }
        val resist = item.stats.single { it.key == "resistance" }
        assertEquals(116.0, defense.value)
        assertEquals(179.0, resist.value)
        assertEquals("Защита", defense.label)
        assertEquals("Сопротивление", resist.label)
        assertEquals(null, defense.bonus)
        assertEquals(null, resist.bonus)
        assertEquals(StatKind.BASE, defense.kind)
        assertEquals(StatKind.BASE, resist.kind)

        val delta = Regex("""\([+\-]\d+(?:[.,]\d+)?\)""")
        for (stat in item.stats) {
            val blob = listOfNotNull(stat.key, stat.label, stat.value?.toString()).joinToString(" ")
            assertFalse("delta leaked into stat: $stat", delta.containsMatchIn(blob))
            assertFalse("overlay | leaked into label: '${stat.label}'", '|' in stat.label)
        }

        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertFalse("summary stats: $parsedBlock", parsedBlock.contains("(-209)"))
        assertFalse("summary stats: $parsedBlock", parsedBlock.contains("(+43)"))
        assertTrue(parsedBlock.contains("Защита: 116"))
        assertTrue(parsedBlock.contains("Сопротивление: 179"))
        assertFalse("pipe junk: $parsedBlock", parsedBlock.contains("Защита (-209)"))
        assertFalse("pipe junk: $parsedBlock", Regex("""Защита\s*\|""").containsMatchIn(parsedBlock))
    }

    @Test
    fun sample_hood_fields() {
        val ocr = FixtureImages.loadText(
            "screenshots/items/волшебный-капюшон/редкий-ii-plus2/ocr.txt",
        )
        val item = ItemCardTextParser().parse(ocr)
        assertEquals("Волшебный капюшон", item.name)
        assertEquals(51, item.power)
        assertEquals(Slot.HELMET, item.slot)
        assertEquals(ItemRank.II, item.tier)
        assertEquals(ItemQuality.RARE, item.quality)
        assertEquals(2, item.enchant)
        assertTrue(item.stats.any { it.key == "mana" && it.value == 22.0 })
        assertEquals(7, item.requirements.level)
    }

    @Test
    fun light_armor_epic_iii_no_socket_lines_is_none() {
        // Live: Epic III «Легкая броня» надето — OCR без «Пустая ячейка», не 7 ячеек.
        val ocr = FixtureImages.loadText(
            "screenshots/items/легкая-броня/эпический-iii/ocr.txt",
        )
        assertFalse(ocr.contains("Пустая ячейка", ignoreCase = true))
        assertFalse(ocr.contains("◆"))

        val item = ItemCardTextParser().parse(ocr)
        assertEquals("Легкая броня", item.name)
        assertEquals(85, item.power)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(GemSockets.NONE, item.gemSockets)
        assertEquals(0, item.gemSockets.total)
        assertEquals(0, item.gemSockets.empty)

        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertFalse("false sockets: $parsedBlock", parsedBlock.contains("Ячейки:"))
    }

    @Test
    fun light_armor_epic_iii_marks_base_vs_affix_kind() {
        val ocr = FixtureImages.loadText(
            "screenshots/items/легкая-броня/эпический-iii/ocr.txt",
        )
        val item = ItemCardTextParser().parse(ocr)

        val defense = item.stats.single { it.key == "defense" }
        val baseResist = item.stats.first { it.key == "resistance" && it.kind == StatKind.BASE }
        val mana = item.stats.single { it.key == "mana" }
        val resistAffix = item.stats.single { it.key == "resistance" && it.kind == StatKind.AFFIX }
        val stealth = item.stats.single { it.key == "stealth" }

        assertEquals(StatKind.BASE, defense.kind)
        assertEquals(81.0, defense.value)
        assertEquals(124.0, baseResist.value)
        assertEquals(StatKind.AFFIX, mana.kind)
        assertEquals(37.0, mana.value)
        assertEquals(32.0, resistAffix.value)
        assertEquals(StatKind.AFFIX, stealth.kind)

        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue("base in summary: $parsedBlock", parsedBlock.contains("Защита: 81"))
        assertTrue("base resist: $parsedBlock", parsedBlock.contains("Сопротивление: 124"))
        assertTrue("affix mana: $parsedBlock", parsedBlock.contains("Мана: +37"))
        assertTrue("affix resist: $parsedBlock", parsedBlock.contains("Сопротивление: +32"))
        assertFalse("base must stay unsigned: $parsedBlock", parsedBlock.contains("Защита: +81"))
    }

    @Test
    fun magic_gloves_plus2_marks_enchant_kind_on_base_with_bonus() {
        val ocr = FixtureImages.loadText(
            "screenshots/items/волшебные-перчатки/эпический-iv-plus2/ocr.txt",
        )
        val item = ItemCardTextParser().parse(ocr)
        assertEquals(2, item.enchant)

        val defense = item.stats.first { it.key == "defense" }
        assertEquals(18.0, defense.value)
        assertEquals(6.0, defense.bonus)
        assertTrue(defense.fromEnchant)
        assertEquals(StatKind.ENCHANT, defense.kind)

        val resistance = item.stats.first { it.key == "resistance" }
        assertEquals(166.0, resistance.value)
        assertEquals(54.0, resistance.bonus)
        assertTrue(resistance.fromEnchant)
        assertEquals(StatKind.ENCHANT, resistance.kind)

        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue("enchant bonus in summary: $parsedBlock", parsedBlock.contains("Защита: 18 +6"))
        assertTrue(parsedBlock.contains("Сопротивление: 166 +54"))
    }

    @Test
    fun caps_empty_socket_lines_at_max_total() {
        val ocr = """
            Легкая броня
            85 Мощь предмета
            Грудь
            III уровень — Эпический
            Пустая ячейка
            Пустая ячейка
            Пустая ячейка
            Пустая ячейка
            Пустая ячейка
            Пустая ячейка
            Пустая ячейка
            Требования
            Уровень: 13
        """.trimIndent()
        val item = ItemCardTextParser().parse(ocr)
        assertEquals(GemSockets.MAX_TOTAL, item.gemSockets.total)
        assertEquals(GemSockets.MAX_TOTAL, item.gemSockets.empty)
    }

    @Test
    fun magic_boots_common_iii_prefers_level_17_over_slash_junk() {
        // Live dump: «Уровень: 17» + хвост «уровень: 1/» → сводка была «Ур. 1».
        val ocr = FixtureImages.loadText(
            "screenshots/items/волшебные-башмаки/обыкновенный-iii/ocr.txt",
        )
        assertTrue(ocr.contains("Уровень: 17"))
        assertTrue(ocr.contains("уровень: 1/"))

        val item = ItemCardTextParser().parse(ocr)
        assertEquals("Волшебные башмаки", item.name)
        assertEquals(27, item.power)
        assertEquals(Slot.BOOTS, item.slot)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)
        assertEquals(17, item.requirements.level)
        assertEquals(12, item.requirements.strength)
        assertEquals(27, item.requirements.intellect)
        assertEquals(ItemRank.I, item.requirements.world)

        val normalized = OcrTextNormalizer.normalize(ocr)
        assertFalse("slash junk kept: $normalized", normalized.contains("уровень: 1/"))
        assertEquals(17, ItemCardTextParser().parse(normalized).requirements.level)

        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue("summary level: $parsedBlock", parsedBlock.contains("Ур. 17"))
        assertFalse("junk level: $parsedBlock", parsedBlock.contains("Ур. 1 ·") || parsedBlock.contains("Ур. 1\n"))
    }

    @Test
    fun heavy_armor_strength_54_survives_ocr_fragment() {
        val ocr = FixtureImages.loadText("screenshots/items/тяжелая-броня/эпический-iv-a2/ocr.txt")
        assertTrue(ocr.contains("Сила: 5^"))
        val parser = ItemCardTextParser()
        val item = parser.parse(ocr)
        assertEquals("Тяжелая броня", item.name)
        assertEquals(196, item.power)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(54, item.requirements.strength)
        assertEquals(15, item.requirements.agility)
        assertEquals(54, parser.parse(OcrTextNormalizer.normalize(ocr)).requirements.strength)

        val head = "Тяжелая броня\n196 Мощь предмета\nГрудь\nIV уровень — Эпический\nТребования\n"
        for (tail in listOf("Сила: 54\nСила: 5", "Сила: 5\nСила: 54", "Сила: 5^\nСила: 54", "Сила: 54\nСила:")) {
            assertEquals(tail, 54, parser.parse(head + tail).requirements.strength)
        }
    }

    @Test
    fun heavy_gauntlets_common_iv_strips_name_slot_and_stat_junk() {
        // Live dump: «[65 Тяжелые рукавицы», «Руки * 8», «140 Защита ы».
        val ocr = FixtureImages.loadText(
            "screenshots/items/тяжелые-рукавицы/обычный-iv/ocr.txt",
        )
        assertTrue(ocr.contains("[65"))
        assertTrue(ocr.contains("Руки * 8"))
        assertTrue(ocr.contains("Защита ы"))

        val item = ItemCardTextParser().parse(ocr)
        assertEquals("Тяжелые рукавицы", item.name)
        assertEquals(64, item.power)
        assertEquals("Руки", item.slotLabel)
        assertEquals(Slot.GLOVES, item.slot)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)

        val defense = item.stats.single { it.key == "defense" }
        val resist = item.stats.single { it.key == "resistance" }
        assertEquals(140.0, defense.value)
        assertEquals(59.0, resist.value)
        assertEquals("Защита", defense.label)
        assertEquals("Сопротивление", resist.label)
        assertFalse("trailing ы: '${defense.label}'", defense.label.contains("ы"))
        assertEquals(24, item.requirements.level)
        assertEquals(64, item.requirements.strength)
        assertEquals(17, item.requirements.agility)
        assertEquals(2, item.gemSockets.empty)

        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue("slot in summary: $parsedBlock", parsedBlock.contains("Руки"))
        assertTrue(parsedBlock.contains("Защита: 140"))
        assertFalse("stat junk: $parsedBlock", parsedBlock.contains("Защита ы"))
        assertFalse("name junk: $parsedBlock", parsedBlock.contains("[65"))
        assertEquals("тяжелые-рукавицы-обыкновенный-iv.png", IconFilename.from(item))
    }

    @Test
    fun pendant_rare_iii_a2_strips_b1_and_restores_tier_from_badge() {
        // Live dump: «Уровень — Редкий» без III и хвост «B1».
        val ocr = FixtureImages.loadText(
            "screenshots/items/подвеска-защиты/редкий-iii-a2/ocr.txt",
        )
        assertTrue(ocr.contains("Уровень — Редкий"))
        assertTrue(ocr.lines().any { it.trim() == "B1" })

        val withoutBadge = ItemCardTextParser().parse(ocr)
        assertEquals(ItemRank.UNKNOWN, withoutBadge.tier)
        assertEquals(ItemQuality.RARE, withoutBadge.quality)
        assertEquals("Подвеска защиты", withoutBadge.name)
        assertFalse("B1 kept: ${withoutBadge.rawOcrText}", withoutBadge.rawOcrText.contains("B1"))

        val item = ItemCardTextParser().parse(ocr, knownTier = ItemRank.III)
        assertEquals("Подвеска защиты", item.name)
        assertEquals(56, item.power)
        assertEquals(Slot.AMULET, item.slot)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemQuality.RARE, item.quality)
        assertEquals(34.0, item.stats.single { it.key == "defense" }.value)
        assertEquals(27.0, item.stats.single { it.key == "health" }.value)
        assertEquals(5.0, item.stats.single { it.key == "visibility" }.value)
        assertEquals(15, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)
        assertTrue(
            "rarity line restored: ${item.rawOcrText}",
            item.rawOcrText.contains("III") && item.rawOcrText.lowercase().contains("редкий"),
        )
        assertFalse(item.rawOcrText.contains("B1"))
        assertFalse(item.rawOcrText.lines().any { it.trim() == "Уровень — Редкий" })

        val normalized = OcrTextNormalizer.normalize(ocr)
        assertFalse(normalized.contains("B1") || normalized.contains("В1"))
        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(parsedBlock.contains("III"))
        assertTrue(parsedBlock.contains("Защита: 34"))
    }

    @Test
    fun amulet_common_iv_keeps_name_below_clipped_window_title() {
        val ocr = FixtureImages.loadText("screenshots/items/амулет-уклонения/обыкновенный-iv/ocr.txt")
        assertEquals("Меч", ocr.lines().first())
        val parser = ItemCardTextParser()
        val item = parser.parse(ocr)
        assertEquals("Амулет уклонения", item.name)
        assertEquals(64, item.power)
        assertEquals(Slot.AMULET, item.slot)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemQuality.COMMON, item.quality)
        assertEquals(32.0, item.stats.single { it.key == "evasion" }.value)
        assertEquals(23, item.requirements.level)
        assertEquals("амулет-уклонения-обыкновенный-iv.png", IconFilename.from(item))

        val body = ocr.substringAfter('\n')
        for (junk in listOf("Меч", "мет", "[| ттрсдмет", "[| тред мет", "в елены", "Молот", "Инвентарь")) {
            assertEquals(junk, "Амулет уклонения", parser.parse("$junk\n$body").name)
            assertEquals(junk, "Амулет уклонения", parser.parse(OcrTextNormalizer.normalize("$junk\n$body")).name)
        }
        // Без строки мощи и без известного названия.
        assertEquals("Амулет уклонения", parser.parse("Меч\nАмулет уклонения\nШея").name)
        assertEquals("Кристалл силы", parser.parse("Меч\nКристалл силы\n64 Мощь предмета\nШея").name)
        assertEquals("Кристалл силы", parser.parse("ттрсдмет\nКристалл силы\n64 Мощь предмета\nШея").name)
        assertEquals(null, parser.parse("Меч\n64 Мощь предмета\nШея").name)
        // Настоящий меч остаётся мечом.
        assertEquals("Меч", parser.parse("ттрсдмет\nМеч\n16 Мощь предмета\nОружие").name)
        assertEquals("Меч", parser.parse(OcrTextNormalizer.normalize("© Меч\n16 Мощь предмета\nОружие")).name)
    }

    @Test
    fun heavy_helmet_vi_reads_power_gems_and_world() {
        val ocr = FixtureImages.loadText("screenshots/items/тяжелый-шлем/эпический-vi-plus8/ocr.txt")
        val parser = ItemCardTextParser()
        for (text in listOf(ocr, OcrTextNormalizer.normalize(ocr))) {
            val item = parser.parse(text)
            assertEquals("Тяжелый шлем", item.name)
            assertEquals(8845, item.power)
            assertEquals(Slot.HELMET, item.slot)
            assertEquals(ItemRank.VI, item.tier)
            assertEquals(ItemQuality.EPIC, item.quality)
            assertEquals(8, item.enchant)
            assertEquals(listOf(124.0, 312.0, 70.0), item.stats.filter { it.key == "health" }.map { it.value })
            val resist = item.stats.filter { it.key == "resistance" }
            assertEquals(listOf(250.0, 26.0, 26.0), resist.map { it.value })
            assertEquals(250.0, resist.first().rangeMax)
            assertEquals(GemSockets(total = 2, empty = 0), item.gemSockets)
            assertEquals(ItemRank.II, item.requirements.world)
            assertEquals(42, item.requirements.level)
            assertEquals(67, item.requirements.strength)
        }

        val live = ocr.replace("VI уровень", "У! уровень")
            .replace("♦ +26", "У +26")
            .replace("Мир: II", "Мир: И")
        val item = parser.parse(OcrTextNormalizer.normalize(live))
        assertEquals(ItemRank.VI, item.tier)
        assertEquals(ItemRank.II, item.requirements.world)
        assertEquals(2, item.gemSockets.filled)
        assertEquals("VI уровень — Эпический", OcrTextNormalizer.normalizeLine("М!уровень — Эпический"))
        assertEquals("Мир: II", OcrTextNormalizer.normalizeLine("Мир: п"))
        assertEquals(ItemQuality.EPIC, parser.parse("ЖЖ уровень — Эпический").quality)
    }

    @Test
    fun light_headgear_epic_vi_keeps_defense_range_and_tier() {
        val live = """
            Предмет
            Легкое наголовье
            696 Мощь предмета
            Голова
            М! уровень — Эпический
            64 Уклонение
            +80 Защита [34 - 81] ‹
            +67 Мана [45 - 90]
            +182 Сопротивление [83 - 211]
            Пустая ячейка
            Пустая ячейка
            Требования
            Мир: II
            Уровень: 42
            Сила: 49
        """.trimIndent()
        val parser = ItemCardTextParser()
        val curly = live.replace("[34 - 81] ‹", "[34 - 81] ‘")
        for (text in listOf(live, OcrTextNormalizer.normalize(live), curly, OcrTextNormalizer.normalize(curly))) {
            val item = parser.parse(text)
            assertEquals(text, "Легкое наголовье", item.name)
            assertEquals(text, 696, item.power)
            assertEquals(text, ItemRank.VI, item.tier)
            assertEquals(text, ItemQuality.EPIC, item.quality)
            val defense = item.stats.single { it.key == "defense" && it.kind == StatKind.AFFIX }
            assertEquals(text, 80.0, defense.value)
            assertEquals(text, 34.0, defense.rangeMin)
            assertEquals(text, 81.0, defense.rangeMax)
            val mana = item.stats.single { it.key == "mana" }
            assertEquals(text, 45.0, mana.rangeMin)
            assertEquals(text, 90.0, mana.rangeMax)
            val resist = item.stats.single { it.key == "resistance" }
            assertEquals(text, 83.0, resist.rangeMin)
            assertEquals(text, 211.0, resist.rangeMax)
            assertEquals(text, GemSockets(total = 2, empty = 2), item.gemSockets)
            assertEquals(text, ItemRank.II, item.requirements.world)
            assertEquals(text, 42, item.requirements.level)
            assertEquals(text, 49, item.requirements.strength)
            val summary = SharedScreenshotRecognizer.formatSummary(item)
            assertTrue(summary, summary.contains("VI"))
            assertTrue(summary, summary.contains("Защита: +80 (34–81)"))
        }
    }

    @Test
    fun light_headgear_epic_vi_a2_reads_tier_and_split_ranges() {
        val live = """
            Предмет
            Легкое наголовье
            672 Мощь предмета
            Голова
            МГ уровень — Эпический
            64 Уклонение
            +41 Защита
            +37 Уклонение
            +190 Сопротивление
            Требования
            Мир: II
            Уровень: 42
            Сила: 49
            [34 - 81]
            [31 - 78]
            [83 - 211]
        """.trimIndent()
        val parser = ItemCardTextParser()
        val normalized = OcrTextNormalizer.normalize(live)
        assertEquals("VI уровень — Эпический", OcrTextNormalizer.normalizeLine("МГ уровень — Эпический"))
        assertEquals("VI уровень — Эпический", OcrTextNormalizer.normalizeLine("\\М!уровень — Эпический"))
        assertTrue(normalized, normalized.contains("[34 - 81]") || normalized.contains("[34-81]"))
        val item = parser.parse(normalized)
        assertEquals("Легкое наголовье", item.name)
        assertEquals(672, item.power)
        assertEquals(ItemRank.VI, item.tier)
        assertEquals(ItemQuality.EPIC, item.quality)
        val defense = item.stats.single { it.key == "defense" }
        assertEquals(41.0, defense.value)
        assertEquals(34.0, defense.rangeMin)
        assertEquals(81.0, defense.rangeMax)
        val evasionAffix = item.stats.single { it.key == "evasion" && it.kind == StatKind.AFFIX }
        assertEquals(37.0, evasionAffix.value)
        assertEquals(31.0, evasionAffix.rangeMin)
        assertEquals(78.0, evasionAffix.rangeMax)
        val resist = item.stats.single { it.key == "resistance" }
        assertEquals(190.0, resist.value)
        assertEquals(83.0, resist.rangeMin)
        assertEquals(211.0, resist.rangeMax)
        assertEquals(0, item.gemSockets.total)
        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary, summary.contains("VI"))
        assertFalse(summary, Regex("""\bII\b""").containsMatchIn(summary.substringBefore("Требования")))
        assertTrue(summary, summary.contains("Защита: +41 (34–81)"))
        assertTrue(summary, summary.contains("Уклонение: +37 (31–78)"))
        assertTrue(summary, summary.contains("Сопротивление: +190 (83–211)"))
    }

    companion object {
        data class Score(val ok: Boolean, val detail: String = "")

        fun scoreAgainstExpected(parsed: ParsedItem, expected: JSONObject): Score {
            val problems = ArrayList<String>()

            val expName = expected.getString("name")
            if (!expName.equals(parsed.name, ignoreCase = true)) {
                problems += "name got=${parsed.name} want=$expName"
            }

            if (expected.has("power")) {
                val want = expected.getInt("power")
                if (parsed.power != want) problems += "power got=${parsed.power} want=$want"
            }

            if (expected.has("slot")) {
                val wantLabel = expected.getString("slot")
                val wantSlot = Slot.parse(wantLabel)
                if (parsed.slot != wantSlot && parsed.slotLabel?.equals(wantLabel, true) != true) {
                    problems += "slot got=${parsed.slotLabel}/${parsed.slot} want=$wantLabel"
                }
            }

            if (expected.has("tier")) {
                val want = ItemRank.parse(expected.getString("tier"))
                if (parsed.tier != want) problems += "tier got=${parsed.tier} want=$want"
            }

            if (expected.has("quality")) {
                val want = ItemQuality.parse(expected.getString("quality"))
                val ui = if (expected.has("qualityUiLabel")) {
                    ItemQuality.parse(expected.getString("qualityUiLabel"))
                } else {
                    want
                }
                if (parsed.quality != want && parsed.quality != ui) {
                    problems += "quality got=${parsed.quality} want=$want"
                }
            }

            if (expected.has("enchant")) {
                val want = expected.getInt("enchant")
                if (parsed.enchant != want) problems += "enchant got=${parsed.enchant} want=$want"
            }

            val leakedDelta = Regex("""\([+\-]\d+(?:[.,]\d+)?\)""")
            for (stat in parsed.stats) {
                if (leakedDelta.containsMatchIn(stat.label) || '|' in stat.label) {
                    problems += "stat ${stat.key} overlay leaked into label '${stat.label}'"
                }
            }

            if (expected.has("stats")) {
                val stats = expected.getJSONObject("stats")
                val keys = stats.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val exp = stats.getJSONObject(key)
                    // *Affix / fromEnchant в expected — конвенция документации; предпочитаем
                    // совпадение по kind, но не валим, если OCR без «+»/без attach → BASE.
                    val preferKind = preferredStatKind(key, exp)
                    var got = parsed.stats.filter { it.key == canonicalStatKey(key) }
                    if (preferKind != null) {
                        val byKind = got.filter { it.kind == preferKind }
                        if (byKind.isNotEmpty()) got = byKind
                    }
                    if (got.isEmpty()) {
                        var soft = parsed.stats.filter { softStatMatch(key, it.key) }
                        if (preferKind != null) {
                            val byKind = soft.filter { it.kind == preferKind }
                            if (byKind.isNotEmpty()) soft = byKind
                        }
                        if (soft.isEmpty()) {
                            problems += "missing stat $key"
                            continue
                        }
                        if (!statValuesMatch(soft, exp)) {
                            problems += "stat $key mismatch soft=${soft.map { it.value }}"
                        }
                    } else if (!statValuesMatch(got, exp)) {
                        problems += "stat $key mismatch got=${got.map { "${it.value}/${it.min}-${it.max}" }}"
                    } else {
                        // Согласованность парсера: если fromEnchant выставлен — kind=ENCHANT.
                        val matched = got.filter { candidateMatchesExpected(it, exp) }
                        if (matched.any { it.fromEnchant } &&
                            matched.none { it.kind == StatKind.ENCHANT }
                        ) {
                            problems += "stat $key fromEnchant without kind=ENCHANT got=${matched.map { it.kind }}"
                        }
                    }
                }
            }

            if (expected.has("gemSockets")) {
                val arr = expected.getJSONArray("gemSockets")
                val wantEmpty = (0 until arr.length()).count {
                    arr.getJSONObject(it).optString("state") == "empty"
                }
                if (parsed.gemSockets.empty != wantEmpty) {
                    problems += "sockets empty got=${parsed.gemSockets.empty} want=$wantEmpty"
                }
            }

            if (expected.has("requirements")) {
                val req = expected.getJSONObject("requirements")
                if (req.has("level") && parsed.requirements.level != req.getInt("level")) {
                    problems += "req.level got=${parsed.requirements.level} want=${req.getInt("level")}"
                }
                if (req.has("strength") && parsed.requirements.strength != req.getInt("strength")) {
                    problems += "req.str got=${parsed.requirements.strength}"
                }
                if (req.has("agility") && parsed.requirements.agility != req.getInt("agility")) {
                    problems += "req.agi got=${parsed.requirements.agility}"
                }
                if (req.has("intellect") && parsed.requirements.intellect != req.getInt("intellect")) {
                    problems += "req.int got=${parsed.requirements.intellect}"
                }
            }

            if (expected.has("effect")) {
                val eff = expected.getJSONObject("effect")
                if (parsed.effect?.amount != eff.optInt("amount") ||
                    parsed.effect?.restores != eff.optString("restores")
                ) {
                    problems += "effect mismatch got=${parsed.effect}"
                }
            }

            return if (problems.isEmpty()) Score(true) else Score(false, problems.joinToString("; "))
        }

        private fun canonicalStatKey(key: String): String = when (key) {
            "defenseAffix" -> "defense"
            "healthAffix", "healthBonus" -> "health"
            "resistanceAffix", "resistanceBonus" -> "resistance"
            "evasionAffix" -> "evasion"
            "physicalAttackAffix" -> "physicalAttack"
            else -> key
        }

        /** Предпочтительный [StatKind] из ключа/флагов expected (мягкий фильтр). */
        private fun preferredStatKind(key: String, exp: JSONObject): StatKind? = when {
            exp.optBoolean("fromEnchant", false) -> StatKind.ENCHANT
            key.endsWith("Affix") -> StatKind.AFFIX
            else -> null
        }

        private fun softStatMatch(expectedKey: String, parsedKey: String): Boolean =
            canonicalStatKey(expectedKey) == parsedKey

        private fun candidateMatchesExpected(
            stat: com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat,
            exp: JSONObject,
        ): Boolean = statValuesMatch(listOf(stat), exp)

        private fun statValuesMatch(got: List<com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat>, exp: JSONObject): Boolean {
            if (exp.has("min") && exp.has("max")) {
                val min = exp.getDouble("min")
                val max = exp.getDouble("max")
                return got.any {
                    close(it.min, min) && close(it.max, max) ||
                        (close(it.value, min) && close(it.rangeMax, max))
                }
            }
            if (exp.has("value")) {
                val value = exp.getDouble("value")
                val rangeOk = if (exp.has("range")) {
                    val range = exp.getJSONArray("range")
                    val r0 = range.getDouble(0)
                    val r1 = range.getDouble(1)
                    got.any { close(it.value, value) && close(it.rangeMin, r0) && close(it.rangeMax, r1) } ||
                        got.any { close(it.value, value) }
                } else {
                    got.any { close(it.value, value) }
                }
                if (!rangeOk) return false
                if (exp.has("bonus")) {
                    val bonus = exp.getDouble("bonus")
                    if (got.none { close(it.bonus, bonus) }) return false
                }
                return true
            }
            return true
        }

        private fun close(a: Double?, b: Double?, eps: Double = 0.011): Boolean {
            if (a == null || b == null) return false
            return abs(a - b) <= eps
        }
    }
}
