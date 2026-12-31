package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class ScreenshotItemParserTest {
    @Test
    fun end_to_end_with_fixture_ocr_and_crop() = runBlocking {
        val variant = "волшебный-капюшон/редкий-ii-plus2"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")

        val parser = ScreenshotItemParser(
            textRecognizer = FixtureTextRecognizer(ocr),
        )
        val item = parser.parse(image)

        assertEquals("Волшебный капюшон", item.name)
        assertEquals(51, item.power)
        assertEquals(2, item.enchant)
        assertNotNull(item.iconBounds)
        val bbox = expected.getJSONObject("icon").getJSONObject("bbox")
        val gt = com.trueflywood.ligmaraquilum.ligmar.model.IntRect(
            bbox.getInt("x"),
            bbox.getInt("y"),
            bbox.getInt("width"),
            bbox.getInt("height"),
        )
        assertTrue(IconCropper.iou(item.iconBounds!!, gt) >= 0.85f)
        assertTrue(item.confidence > 0.5f)
    }

    @Test
    fun boots_without_plus_do_not_invent_enchant_from_badge_ocr() = runBlocking {
        val variant = "волшебные-башмаки/эпический-iii"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")
        assertTrue("fixture OCR must not contain standalone +N", !Regex("""(?m)^\+\d+$""").containsMatchIn(ocr))

        // Регрессия: OCR угла иконки врёт «+5» (стрелка/ромб/арт) — enchant остаётся null.
        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = ocr,
                enchantBadgeText = "+5",
            ),
        )
        val item = parser.parse(image)
        assertEquals("Волшебные башмаки", item.name)
        assertNull(item.enchant)
        assertEquals(
            "волшебные-башмаки-эпический-iii.png",
            IconFilename.from(item),
        )
    }

    @Test
    fun hood_enchant_from_tooltip_when_badge_ocr_missing() = runBlocking {
        val variant = "волшебный-капюшон/редкий-ii-plus2"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")

        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = ocr,
                enchantBadgeText = "", // бейдж не прочитался — заточка из tooltip
            ),
        )
        val item = parser.parse(image)
        assertEquals(2, item.enchant)
    }

    @Test
    fun hood_icon_badge_fills_enchant_when_tooltip_misses_plus() = runBlocking {
        val variant = "волшебный-капюшон/редкий-ii-plus2"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")
            .lines()
            .filterNot { it.trim() == "+2" }
            .joinToString("\n")

        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = ocr,
                enchantBadgeText = "+2",
            ),
        )
        val item = parser.parse(image)
        assertEquals(2, item.enchant)
        assertTrue(IconFilename.from(item)!!.contains("-plus2"))
    }

    @Test
    fun pendant_badge_fills_tier_when_tooltip_has_quality_only() = runBlocking {
        // Live v0.1.39: OCR «Уровень — Редкий» без III, бейдж на иконке белый III.
        val variant = "подвеска-защиты/редкий-iii"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val liveOcr = """
            Предмет
            Подвеска защиты
            56 Мощь предмета
            Шея
            Уровень — Редкий
            34 Защита
            +27 Здоровье [20 - 40]
            +5 Заметность [2 - 8]
            Требования
            мир: I
            Уровень: 15
        """.trimIndent()

        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = liveOcr,
                enchantBadgeText = "",
                tierBadgeText = "", // Tess бейджа пустой — тир с пластины иконки
            ),
        )
        val item = parser.parse(image)
        assertEquals("Подвеска защиты", item.name)
        assertEquals(ItemQuality.RARE, item.quality)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemRank.III, item.rank)
        assertEquals("подвеска-защиты-редкий-iii.png", IconFilename.from(item))
        assertTrue(
            SharedScreenshotRecognizer.formatSummary(item)
                .contains("Редкий"),
        )
        assertTrue(
            SharedScreenshotRecognizer.formatSummary(item)
                .contains("III"),
        )
    }

    @Test
    fun pendant_a2_badge_restores_rarity_line_and_drops_b1() = runBlocking {
        val variant = "подвеска-защиты/редкий-iii-a2"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val liveOcr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")
        assertTrue(liveOcr.contains("Уровень — Редкий"))
        assertTrue(liveOcr.lines().any { it.trim() == "B1" })

        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = liveOcr,
                enchantBadgeText = "",
                tierBadgeText = "",
            ),
        )
        val item = parser.parse(image)
        assertEquals("Подвеска защиты", item.name)
        assertEquals(ItemQuality.RARE, item.quality)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(27.0, item.stats.single { it.key == "health" }.value)
        assertEquals(5.0, item.stats.single { it.key == "visibility" }.value)
        assertFalse("B1 in dump: ${item.rawOcrText}", item.rawOcrText.contains("B1"))
        assertTrue(
            "rarity line: ${item.rawOcrText}",
            item.rawOcrText.lines().any { line ->
                line.contains("III") && line.lowercase().contains("редкий")
            },
        )
        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary.contains("III"))
        assertEquals("подвеска-защиты-редкий-iii.png", IconFilename.from(item))
        val bbox = expected.getJSONObject("icon").getJSONObject("bbox")
        val gt = com.trueflywood.ligmaraquilum.ligmar.model.IntRect(
            bbox.getInt("x"),
            bbox.getInt("y"),
            bbox.getInt("width"),
            bbox.getInt("height"),
        )
        assertTrue(item.iconBounds != null && IconCropper.iou(item.iconBounds!!, gt) >= 0.85f)
    }

    @Test
    fun pendant_badge_ocr_sha_fills_tier() = runBlocking {
        val variant = "подвеска-защиты/редкий-iii"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val liveOcr = """
            Подвеска защиты
            56 Мощь предмета
            Шея
            Уровень — Редкий
            Требования
            мир: I
            Уровень: 15
        """.trimIndent()

        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = liveOcr,
                enchantBadgeText = "",
                tierBadgeText = "Ш",
            ),
        )
        val item = parser.parse(image)
        assertEquals(ItemRank.III, item.tier)
    }

    @Test
    fun boots_badge_preferred_when_tooltip_roman_is_one_cyrillic_i() = runBlocking {
        // Live v0.1.41/42: OCR `1И уровень — Обычный` → I; бейдж на иконке III.
        val variant = "волшебные-башмаки/эпический-iii"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val liveOcr = """
            Предмет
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

        // Даже если текстовый путь уже чинит 1И→III, garbled prefix → бейдж.
        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = liveOcr,
                enchantBadgeText = "",
                tierBadgeText = "III",
            ),
        )
        val item = parser.parse(image)
        assertEquals("Волшебные башмаки", item.name)
        assertEquals(ItemRank.III, item.tier)
        assertEquals(ItemRank.III, item.rank)
        assertEquals(ItemQuality.COMMON, item.quality)
        assertTrue(
            SharedScreenshotRecognizer.formatSummary(item)
                .contains("III"),
        )
    }

    @Test
    fun ring_iv_one_backslash_stays_iv_even_if_badge_visual_disagrees() = runBlocking {
        // Live v0.1.46: OCR `1\ уровень – Эпический`, UI IV; сводка была III.
        val variant = "драгоценное-кольцо/эпический-iv"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val liveOcr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")

        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = liveOcr,
                enchantBadgeText = "",
                tierBadgeText = "IV",
            ),
        )
        val item = parser.parse(image)
        assertEquals("Драгоценное кольцо", item.name)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(ItemRank.IV, item.rank)
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals("драгоценное-кольцо-эпический-iv.png", IconFilename.from(item))
        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue("summary IV: $summary", summary.contains("IV"))
        assertTrue("summary epic: $summary", summary.contains("Эпический"))
        assertFalse("summary not III: $summary", Regex("""\bIII\b""").containsMatchIn(summary))
        assertFalse("ocr not III: ${item.rawOcrText}", Regex("""\bIII\b""").containsMatchIn(item.rawOcrText))

        // Визуальный бейдж / пустой OCR не должен затирать канонизированный `1\`→IV.
        val withoutBadgeOcr = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = liveOcr,
                enchantBadgeText = "",
                tierBadgeText = "",
            ),
        ).parse(image)
        assertEquals(ItemRank.IV, withoutBadgeOcr.tier)
        assertEquals(ItemQuality.EPIC, withoutBadgeOcr.quality)
    }

    @Test
    fun light_armor_common_iv_drops_compare_deltas_from_stats() = runBlocking {
        val variant = "легкая-броня/обычный-iv"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val liveOcr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")

        val parser = ScreenshotItemParser(
            textRecognizer = RegionAwareTextRecognizer(
                defaultText = liveOcr,
                enchantBadgeText = "",
                tierBadgeText = "IV",
            ),
        )
        val item = parser.parse(image)
        assertEquals("Легкая броня", item.name)
        assertEquals(64, item.power)
        assertEquals(ItemQuality.COMMON, item.quality)
        assertEquals(ItemRank.IV, item.tier)
        assertEquals(116.0, item.stats.single { it.key == "defense" }.value)
        assertEquals(179.0, item.stats.single { it.key == "resistance" }.value)
        val delta = Regex("""\([+\-]\d+(?:[.,]\d+)?\)""")
        for (stat in item.stats) {
            assertFalse("delta in $stat", delta.containsMatchIn(stat.label))
            assertFalse("pipe in '${stat.label}'", '|' in stat.label)
        }
        val parsedBlock = SharedScreenshotRecognizer.formatSummary(item)
        assertFalse(parsedBlock.contains("(-209)"))
        assertFalse(parsedBlock.contains("(+43)"))
        assertTrue(parsedBlock.contains("Защита: 116"))
        assertTrue(parsedBlock.contains("Сопротивление: 179"))
        assertEquals("легкая-броня-обыкновенный-iv.png", IconFilename.from(item))
    }

    @Test
    fun heavy_armor_rereads_broken_strength_from_bottom_frame() = runBlocking {
        val dir = "screenshots/items/тяжелая-броня/эпический-iv-a2"
        val top = FixtureImages.loadArgb("$dir/top.jpg")
        val bottom = FixtureImages.loadArgb("$dir/bottom.jpg")
        val topText = FixtureImages.loadText("$dir/ocr.txt").substringBefore("Сила: 54")
        val bottomRoi = TextRegionCropper.forItemCard(bottom, null)
        val recognizer = object : TextRecognizer {
            override suspend fun recognize(image: ArgbImage): RecognitionResult {
                val text = when {
                    image.width == bottomRoi.width && image.height == bottomRoi.height -> {
                        val gray = image.pixels.all { p ->
                            (p shr 16 and 0xFF) == (p shr 8 and 0xFF) && (p shr 8 and 0xFF) == (p and 0xFF)
                        }
                        "Требования\nМир: I\nУровень: 21\nСила: ${if (gray) "54" else "5^"}\nЛовкость: 15"
                    }
                    image.width > 600 -> topText
                    else -> ""
                }
                return RecognitionResult(lines = text.lines(), fullText = text)
            }
        }
        val item = ScreenshotItemParser(textRecognizer = recognizer).parse(
            listOf(
                ScreenshotItemParser.Frame(top, ScreenshotItemParser.Frame.Role.TOP),
                ScreenshotItemParser.Frame(bottom, ScreenshotItemParser.Frame.Role.BOTTOM),
            ),
        )
        assertEquals("Тяжелая броня", item.name)
        assertEquals(54, item.requirements.strength)
        assertEquals(15, item.requirements.agility)
        assertEquals(21, item.requirements.level)
        assertNull(item.enchant)
    }

    @Test
    fun light_headgear_vi_badge_fills_tier_when_tooltip_prefix_is_garbled() = runBlocking {
        val cases = listOf(
            Triple(
                "легкое-наголовье/эпический-vi",
                """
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
                """.trimIndent(),
                696,
            ),
            Triple(
                "легкое-наголовье/эпический-vi-a2",
                """
                    Легкое наголовье
                    672 Мощь предмета
                    Голова
                    МГ уровень — Эпический
                    64 Уклонение
                    +41 Защита [34 - 81]
                    +37 Уклонение [31 - 78]
                    +190 Сопротивление [83 - 211]
                    Требования
                    Мир: II
                    Уровень: 42
                    Сила: 49
                """.trimIndent(),
                672,
            ),
        )
        for ((variant, liveOcr, power) in cases) {
            val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
            val source = expected.getJSONObject("icon").getString("source")
            val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
            val parser = ScreenshotItemParser(
                textRecognizer = RegionAwareTextRecognizer(
                    defaultText = liveOcr,
                    enchantBadgeText = "",
                    tierBadgeText = "",
                ),
            )
            val item = parser.parse(image)
            assertEquals(variant, "Легкое наголовье", item.name)
            assertEquals(variant, power, item.power)
            assertEquals(variant, ItemRank.VI, item.tier)
            assertEquals(variant, ItemQuality.EPIC, item.quality)
            val summary = SharedScreenshotRecognizer.formatSummary(item)
            assertTrue("$variant summary VI: $summary", summary.contains("VI"))
            assertFalse("$variant summary not IV: $summary", Regex("""Эпический · IV""").containsMatchIn(summary))
            val bbox = expected.getJSONObject("icon").getJSONObject("bbox")
            val gt = com.trueflywood.ligmaraquilum.ligmar.model.IntRect(
                bbox.getInt("x"),
                bbox.getInt("y"),
                bbox.getInt("width"),
                bbox.getInt("height"),
            )
            assertTrue(variant, item.iconBounds != null && IconCropper.iou(item.iconBounds!!, gt) >= 0.85f)
        }
    }

    /**
     * Отдаёт отдельный текст для кропов бейджей иконки
     * ([TextRegionCropper.iconEnchantBadge] / preprocess tier badge).
     */
    private class RegionAwareTextRecognizer(
        private val defaultText: String,
        private val enchantBadgeText: String,
        private val tierBadgeText: String? = null,
    ) : TextRecognizer {
        override suspend fun recognize(image: ArgbImage): RecognitionResult {
            val text = when {
                looksLikePreprocessedTierBadge(image) -> tierBadgeText ?: defaultText
                looksLikeEnchantBadgeCrop(image) -> enchantBadgeText
                else -> defaultText
            }
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            return RecognitionResult(lines = lines, fullText = text)
        }

        private fun looksLikeEnchantBadgeCrop(image: ArgbImage): Boolean {
            // Бейдж заточки — небольшой crop угла иконки (~80×60 у фикстур 168×190).
            return image.width in 16..120 && image.height in 16..100 &&
                image.width <= image.height * 2
        }

        /** После [IconTierBadge.preprocessForOcr] ×4 — крупный ч/б квадрат. */
        private fun looksLikePreprocessedTierBadge(image: ArgbImage): Boolean {
            if (tierBadgeText == null) return false
            if (image.width < 64 || image.height < 64) return false
            // Бинаризация: почти только чёрный/белый.
            var extreme = 0
            val step = maxOf(1, image.width * image.height / 200)
            var i = 0
            while (i < image.pixels.size) {
                val p = image.pixels[i]
                val r = (p shr 16) and 0xFF
                if (r <= 5 || r >= 250) extreme++
                i += step
            }
            val samples = (image.pixels.size + step - 1) / step
            return extreme * 100 >= samples * 85
        }
    }
}
