package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.SharedImageStore
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class FrameGroupingTest {
    private val helmet = "тяжелый-шлем/эпический-vi-plus8"
    private val pendant = "подвеска-защиты/редкий-iii"
    private val armor = "легкая-броня/редкий-iii"

    /** Отдаёт текст кадра, из которого вырезана основная область OCR. */
    private class PerFrameRecognizer(frames: List<Pair<String, String>>) : TextRecognizer {
        private val texts = HashMap<Int, String>()

        init {
            for ((path, text) in frames) {
                val image = SharedScreenshotRecognizer.loadArgb(file(path))
                texts[TextRegionCropper.forItemCard(image, IconCropper().find(image)?.bounds).pixels.contentHashCode()] = text
                texts[TextRegionCropper.forItemCard(image, null).pixels.contentHashCode()] = text
            }
        }

        override suspend fun recognize(image: ArgbImage): RecognitionResult {
            val text = texts[image.pixels.contentHashCode()].orEmpty()
            return RecognitionResult(text.lines(), text)
        }
    }

    private fun ocr(variant: String) = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")

    private fun shared(id: String, path: String, at: Long) = SharedImageStore.Item(id, file(path), "$id.jpg", at)

    @Test
    fun two_complete_cards_added_in_a_row_stay_separate() = runBlocking {
        val items = listOf(
            shared("pendant", "$pendant/full_a.jpg", 1_000L),
            shared("helmet", "$helmet/full.jpg", 30_000L),
        )
        // По времени и ширине кадры выглядят как пара top+bottom.
        assertTrue(ScreenshotGrouper.group(items).single().multiFrame)

        val recognizer = PerFrameRecognizer(
            listOf("$pendant/full_a.jpg" to ocr(pendant), "$helmet/full.jpg" to ocr(helmet)),
        )
        val cards = SharedScreenshotRecognizer(recognizer).recognize(items)
        assertEquals(listOf(listOf("helmet"), listOf("pendant")), cards.map { it.sourceIds })
        assertFalse(cards.any { it.multiFrame })
        val item = cards.first().item
        assertEquals("Тяжелый шлем", item.name)
        assertEquals(8845, item.power)
        assertEquals("Голова", item.slotLabel)
        assertEquals(ItemRank.VI, item.tier)
        assertEquals(743, item.iconBounds!!.x)
        assertNotNull(cards.first().iconBitmap)
        assertEquals("Подвеска защиты", cards.last().item.name)
    }

    @Test
    fun scrolled_card_is_still_merged_after_another_item() = runBlocking {
        val top = ocr(armor).substringBefore("Требования")
        val bottom = "Требования" + ocr(armor).substringAfter("Требования")
        val recognizer = PerFrameRecognizer(
            listOf(
                "$helmet/full.jpg" to ocr(helmet),
                "$armor/top.jpg" to top,
                "$armor/bottom.jpg" to bottom,
            ),
        )
        val cards = SharedScreenshotRecognizer(recognizer).recognize(
            listOf(
                shared("helmet", "$helmet/full.jpg", 1_000L),
                shared("top", "$armor/top.jpg", 20_000L),
                shared("bottom", "$armor/bottom.jpg", 30_000L),
            ),
        )
        assertEquals(listOf(listOf("top", "bottom"), listOf("helmet")), cards.map { it.sourceIds })
        assertTrue(cards.first().multiFrame)
        assertEquals("Легкая броня", cards.first().item.name)
        assertNotNull(cards.first().item.requirements.level)

        val reversed = ScreenshotGrouper.resolve(
            listOf(
                shared("bottom", "$armor/bottom.jpg", 1_000L),
                shared("top", "$armor/top.jpg", 2_000L),
            ),
        ) { ScreenshotGrouper.FrameContent(hasHeader = it.id == "top", hasIcon = it.id == "top") }
        assertEquals(listOf("top", "bottom"), reversed.single().frames.map { it.id })
    }

    @Test
    fun every_fixture_has_header_and_requirements_alone_do_not() {
        val parser = ItemCardTextParser()
        for (variant in FixtureImages.listVariantDirs()) {
            val text = ocr(variant)
            assertTrue(variant, parser.hasCardHeader(text))
            if (text.contains("Требования")) {
                val tail = "Требования" + text.substringAfter("Требования")
                assertFalse("$variant: $tail", parser.hasCardHeader(tail))
            }
        }
    }

    @Test
    fun orange_badge_gives_vi_when_text_prefix_is_unreadable() = runBlocking {
        val image = FixtureImages.loadArgb("screenshots/items/$helmet/full.jpg")
        val text = ocr(helmet).replace("VI уровень", "ЖЖ уровень")
        val item = ScreenshotItemParser(textRecognizer = FixtureTextRecognizer(text)).parse(image)
        assertEquals(ItemRank.VI, item.tier)
        assertEquals("тяжелый-шлем-эпический-vi-plus8.png", IconFilename.from(item))
    }

    private companion object {
        fun file(path: String): File =
            File(requireNotNull(FrameGroupingTest::class.java.classLoader?.getResource("screenshots/items/$path")).toURI())
    }
}
