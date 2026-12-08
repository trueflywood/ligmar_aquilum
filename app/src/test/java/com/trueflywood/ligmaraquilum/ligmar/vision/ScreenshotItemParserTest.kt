package com.trueflywood.ligmaraquilum.ligmar.vision

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    /**
     * Отдаёт отдельный текст для кропа [TextRegionCropper.iconEnchantBadge]
     * (правый нижний угол иконки — обычно меньше основного ROI).
     */
    private class RegionAwareTextRecognizer(
        private val defaultText: String,
        private val enchantBadgeText: String,
    ) : TextRecognizer {
        override suspend fun recognize(image: ArgbImage): RecognitionResult {
            val text = if (looksLikeEnchantBadgeCrop(image)) enchantBadgeText else defaultText
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            return RecognitionResult(lines = lines, fullText = text)
        }

        private fun looksLikeEnchantBadgeCrop(image: ArgbImage): Boolean {
            // Бейдж заточки — небольшой crop угла иконки (~80×60 у фикстур 168×190).
            return image.width in 16..120 && image.height in 16..100 &&
                image.width <= image.height * 2
        }
    }
}
