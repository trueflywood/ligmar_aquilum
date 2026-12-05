package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import org.junit.Assert.assertEquals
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
        assertTrue(item.stats.any { it.key == "magicAttack" && it.value == 27.0 && it.bonus == 24.0 })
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
        assertEquals(ItemQuality.EPIC, item.quality)
        assertEquals(19, item.requirements.level)
        assertEquals(ItemRank.I, item.requirements.world)
    }
}
