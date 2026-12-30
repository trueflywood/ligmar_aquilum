package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Уменьшенный кадр 495×592 легендарных наручей VIII. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class SmallLegendaryCardTest {
    private val dir = "screenshots/items/легкие-наручи/легендарный-viii-plus6"
    private val ocr = FixtureImages.loadText("$dir/ocr.txt")
    private val image = FixtureImages.loadArgb("$dir/full.jpg")

    /** Сырой вывод Tesseract с увеличенной области этого кадра. */
    private val live = """
        Предмет
        ® Легкие наручи
        15,590 Мощь предмета
        Руки
        УШ уровень — Легендарный
        144 Защита
        226 Сопротивление
        +181 Здоровье
        -7% Время активации 7]
        +4 Ловкость И -4]
        +211 Сопротивление [83 - 211]
        + Пустая ячейка
        + Пустая ячейка
        Требования
        Мир: ИП
        Уровень: 45
        Сила: 49
        Ловкость: 50
    """.trimIndent()

    private fun assertCard(item: ParsedItem) {
        assertEquals("Легкие наручи", item.name)
        assertEquals(15590, item.power)
        assertEquals("Руки", item.slotLabel)
        assertEquals(Slot.GLOVES, item.slot)
        assertEquals(ItemRank.VIII, item.tier)
        assertEquals(ItemQuality.LEGENDARY, item.quality)
        assertEquals(
            listOf(
                "defense" to 144.0,
                "resistance" to 226.0,
                "health" to 181.0,
                "castTimeReduction" to -7.0,
                "agility" to 4.0,
                "resistance" to 211.0,
            ),
            item.stats.map { it.key to it.value },
        )
        val cast = item.stats[3]
        assertEquals("Время активации", cast.label)
        assertEquals("%", cast.unit)
        assertEquals(1.0 to 4.0, item.stats[4].rangeMin to item.stats[4].rangeMax)
        assertEquals(83.0 to 211.0, item.stats[5].rangeMin to item.stats[5].rangeMax)
        assertEquals(GemSockets(total = 2, empty = 2), item.gemSockets)
        assertEquals(ItemRank.II, item.requirements.world)
        assertEquals(45, item.requirements.level)
        assertEquals(49, item.requirements.strength)
        assertEquals(50, item.requirements.agility)
    }

    private suspend fun recognize(raw: String): ParsedItem =
        ScreenshotItemParser(textRecognizer = NormalizingTextRecognizer(FixtureTextRecognizer(raw))).parse(image)

    @Test
    fun fixture_and_live_text_give_the_whole_card() = runBlocking {
        val parsed = ItemCardTextParser().parse(ocr)
        assertCard(parsed)
        assertEquals(6, parsed.enchant)
        assertEquals(7.0 to 7.0, parsed.stats[3].rangeMin to parsed.stats[3].rangeMax)

        val item = recognize(live)
        assertCard(item)
        assertEquals(7.0 to 7.0, item.stats[3].rangeMin to item.stats[3].rangeMax)
        assertTrue(IconCropper.iou(item.iconBounds!!, IntRect(374, 62, 96, 108)) >= 0.95f)
    }

    @Test
    fun other_ocr_variants_of_the_same_card() = runBlocking {
        for (prefix in listOf("У!", "УИ", "11", "1И", "1!", "МИ")) {
            val item = recognize(live.replace("УШ уровень", "$prefix уровень"))
            assertCard(item)
            assertTrue(item.rawOcrText, item.rawOcrText.contains("VIII уровень"))
        }
        for (tail in listOf("т", "т\"", "п", "|)", "[7]")) {
            assertCard(recognize(live.replace("активации 7]", "активации $tail")))
        }
        for (globe in listOf("Ф", "ФФ", "№", "№)", "@®", "Р")) {
            assertCard(recognize(live.replace("® Легкие", "$globe Легкие")))
        }
        for (world in listOf("И", "П", "ПИ", "1\nМир: И", "И\nМир: 1")) {
            assertCard(recognize(live.replace("Мир: ИП", "Мир: $world")))
        }
    }

    @Test
    fun text_region_keeps_left_edge_and_is_enlarged() {
        val roi = TextRegionCropper.forItemCard(image, IntRect(374, 62, 96, 108))
        // Область от x=0 до x=385, увеличенная втрое.
        assertEquals(385 * 3, roi.width)
        assertEquals(image.height * 3, roi.height)
    }

    @Test
    fun missing_power_line_is_retried_at_another_scale() = runBlocking {
        val recognizer = object : TextRecognizer {
            var calls = 0
            override suspend fun recognize(image: ArgbImage): RecognitionResult {
                val text = if (calls++ == 0) live.replace("15,590 Мощь предмета", "ИЕ ..") else live
                return RecognitionResult(text.lines(), text)
            }
        }
        assertCard(ScreenshotItemParser(textRecognizer = NormalizingTextRecognizer(recognizer)).parse(image))
    }
}
