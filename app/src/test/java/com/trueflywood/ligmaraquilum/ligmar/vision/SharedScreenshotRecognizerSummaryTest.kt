package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedScreenshotRecognizerSummaryTest {
    @Test
    fun summaryHidesServiceLines() {
        val item = ParsedItem(
            name = "Волшебные брюки",
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            aquilumNotePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
            confidence = 0.7f,
        )
        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary.contains("Волшебные брюки"))
        assertFalse(summary, summary.contains("Aquilum"))
        assertFalse(summary, summary.contains("Ligmar Online/"))
        assertFalse(summary, summary.contains("уверенность"))
        assertFalse(summary, summary.contains("иконка"))
    }

    @Test
    fun weakRecognitionIsFlaggedForSparseCards() {
        assertTrue(SharedScreenshotRecognizer.isWeakRecognition(ParsedItem()))
        assertTrue(SharedScreenshotRecognizer.isWeakRecognition(ParsedItem(name = "Шлем")))
        assertFalse(
            SharedScreenshotRecognizer.isWeakRecognition(
                ParsedItem(
                    name = "Шлем",
                    quality = ItemQuality.RARE,
                    tier = ItemRank.II,
                    power = 40,
                ),
            ),
        )
    }

    @Test
    fun fixtureCardsAreNotWeakRecognition() {
        val parser = ItemCardTextParser()
        val weak = FixtureImages.listVariantDirs().filter { variant ->
            val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")
            SharedScreenshotRecognizer.isWeakRecognition(parser.parse(ocr))
        }
        assertTrue("weak fixtures: $weak", weak.isEmpty())
    }

    @Test
    fun summaryHidesRawOcrText() {
        val item = ParsedItem(
            name = "Волшебные брюки",
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            rawOcrText = "Волшебные брюки\nсырой текст распознавания",
            confidence = 0.7f,
        )
        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertTrue(summary, summary.startsWith("Волшебные брюки"))
        assertTrue(summary, summary.contains("Эпический"))
        assertFalse(summary, summary.contains("OCR"))
        assertFalse(summary, summary.contains("сырой текст распознавания"))
    }

    @Test
    fun formatStatLine_signsAffix_keepsBaseUnsigned() {
        val base = ParsedStat(
            key = "defense",
            label = "Защита",
            value = 81.0,
            kind = StatKind.BASE,
        )
        val affix = ParsedStat(
            key = "resistance",
            label = "Сопротивление",
            value = 32.0,
            rangeMin = 22.0,
            rangeMax = 80.0,
            kind = StatKind.AFFIX,
        )
        val negAffix = ParsedStat(
            key = "physicalDamageTaken",
            label = "Получаемый физ. урон",
            value = -1.0,
            unit = "%",
            rangeMin = 1.0,
            rangeMax = 1.0,
            kind = StatKind.AFFIX,
        )
        val enchanted = ParsedStat(
            key = "defense",
            label = "Защита",
            value = 18.0,
            bonus = 6.0,
            fromEnchant = true,
            kind = StatKind.ENCHANT,
        )

        assertEquals("Защита: 81", SharedScreenshotRecognizer.formatStatLine(base))
        assertEquals(
            "Сопротивление: +32 (22–80)",
            SharedScreenshotRecognizer.formatStatLine(affix),
        )
        assertEquals(
            "Получаемый физ. урон: -1% (1–1)",
            SharedScreenshotRecognizer.formatStatLine(negAffix),
        )
        assertEquals("Защита: 18 +6", SharedScreenshotRecognizer.formatStatLine(enchanted))

        val summary = SharedScreenshotRecognizer.formatSummary(
            ParsedItem(
                name = "Легкая броня",
                stats = listOf(base, affix),
                confidence = 0.8f,
            ),
        )
        assertTrue(summary.contains("Защита: 81"))
        assertTrue(summary.contains("Сопротивление: +32"))
        assertFalse(summary.contains("Защита: +81"))
    }
}
