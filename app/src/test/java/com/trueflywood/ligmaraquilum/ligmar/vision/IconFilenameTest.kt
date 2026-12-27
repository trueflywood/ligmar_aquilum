package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class IconFilenameTest {
    @Test
    fun builds_cyrillic_kebab_with_plus() {
        assertEquals(
            "волшебный-капюшон-редкий-ii-plus2.png",
            IconFilename.from(
                ParsedItem(
                    name = "Волшебный капюшон",
                    quality = ItemQuality.RARE,
                    tier = ItemRank.II,
                    enchant = 2,
                ),
            ),
        )
        assertEquals(
            "кулон-сопротивления-эпический-iii-plus3.png",
            IconFilename.from(
                ParsedItem(
                    name = "Кулон сопротивления",
                    quality = ItemQuality.EPIC,
                    tier = ItemRank.III,
                    enchant = 3,
                ),
            ),
        )
        assertEquals(
            "плащ-редкий-iii-plus3.png",
            IconFilename.from(
                ParsedItem(
                    name = "Плащ",
                    quality = ItemQuality.RARE,
                    tier = ItemRank.III,
                    enchant = 3,
                ),
            ),
        )
    }

    @Test
    fun omits_plus_when_no_enchant() {
        assertEquals(
            "легкая-броня-эпический-iv.png",
            IconFilename.from(
                ParsedItem(
                    name = "Легкая броня",
                    quality = ItemQuality.EPIC,
                    tier = ItemRank.IV,
                ),
            ),
        )
    }

    @Test
    fun maps_obychnyy_ui_to_obyknovennyy_slug() {
        assertEquals(
            "обыкновенный",
            IconFilename.qualitySlug(ItemQuality.COMMON),
        )
        assertEquals(
            "драгоценное-кольцо-обыкновенный-iii.png",
            IconFilename.from(
                ParsedItem(
                    name = "Драгоценное кольцо",
                    quality = ItemQuality.COMMON,
                    tier = ItemRank.III,
                ),
            ),
        )
    }

    @Test
    fun slugify_folds_yo_and_spaces() {
        assertEquals("легкая-броня", IconFilename.slugify("Лёгкая броня"))
        assertEquals("волшебный-капюшон", IconFilename.slugify("Волшебный  капюшон"))
        assertNull(IconFilename.slugify("   "))
    }

    @Test
    fun summary_hides_icon_filename() {
        val item = ParsedItem(
            name = "Волшебный капюшон",
            quality = ItemQuality.RARE,
            tier = ItemRank.II,
            enchant = 2,
            power = 100,
        )
        val summary = SharedScreenshotRecognizer.formatSummary(item)
        assertEquals("волшебный-капюшон-редкий-ii-plus2.png", IconFilename.from(item))
        assertFalse(summary, summary.contains(".png"))
    }

    @Test
    fun returns_null_when_incomplete() {
        assertNull(
            IconFilename.from(
                ParsedItem(name = "Плащ", quality = ItemQuality.EPIC),
            ),
        )
        assertNull(
            IconFilename.from(
                ParsedItem(quality = ItemQuality.EPIC, tier = ItemRank.III),
            ),
        )
    }
}
