package com.trueflywood.ligmaraquilum.ligmar

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsedItemEnricherTest {
    @Test
    fun fillsGapsFromNoteWithoutOverwritingOcr() {
        val note = ItemNoteParser.parse(
            markdown = readFixture("fixtures/ligmar/items/volshebnye-bryuki.md"),
            notePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
        )
        val ocr = ParsedItem(
            name = "Волшебные брюки",
            power = null,
            slotLabel = null,
            slot = Slot.UNKNOWN,
            tier = ItemRank.IV,
            quality = ItemQuality.EPIC,
            stats = emptyList(),
            requirements = ParsedRequirements(level = 16),
            confidence = 0.4f,
        )

        val enriched = ParsedItemEnricher.enrich(ocr, note)

        assertEquals("Волшебные брюки", enriched.name)
        assertEquals("Ligmar Online/Предметы/Штаны/Волшебные брюки.md", enriched.aquilumNotePath)
        assertEquals(95, enriched.power) // вариант Эпик IV
        assertEquals("Ноги", enriched.slotLabel)
        assertEquals(Slot.PANTS, enriched.slot)
        assertEquals(ItemRank.IV, enriched.tier)
        assertEquals(ItemQuality.EPIC, enriched.quality)
        assertTrue(enriched.stats.isNotEmpty())
        assertEquals(16, enriched.requirements.level)
        assertEquals(11, enriched.requirements.strength)
        assertEquals(23, enriched.requirements.intellect)
        assertTrue(enriched.confidence > ocr.confidence)
    }

    @Test
    fun keepsOcrStatsAndPower() {
        val note = ItemNoteParser.parse(
            markdown = readFixture("fixtures/ligmar/items/volshebnye-bryuki.md"),
            notePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
        )
        val ocr = ParsedItem(
            name = "волшебные брюки",
            power = 83,
            slotLabel = "Ноги",
            slot = Slot.PANTS,
            tier = ItemRank.III,
            quality = ItemQuality.EPIC,
            stats = listOf(
                com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat(
                    key = "defense",
                    label = "Защита",
                    value = 22.0,
                ),
            ),
            confidence = 0.8f,
        )

        val enriched = ParsedItemEnricher.enrich(ocr, note)
        assertEquals(83, enriched.power)
        assertEquals(1, enriched.stats.size)
        assertEquals(22.0, enriched.stats.first().value)
        assertEquals("Волшебные брюки", enriched.name) // канон из базы
    }

    @Test
    fun namesMatchIgnoresCaseAndYo() {
        assertTrue(ParsedItemEnricher.namesMatch("Волшебные брюки", "волшебные брюки"))
        assertTrue(ParsedItemEnricher.namesMatch("Шлем берсерка", "Шлем берсерка"))
        assertNull(ParsedItemEnricher.normalizeName("   "))
    }

    @Test
    fun doesNotFillSocketsFromNoteWhenOcrHasNone() {
        // Регрессия: «Легкая броня» Epic III без строк ячеек → не «7 пустых / 7» из md.
        val note = ItemNoteParser.parse(
            markdown = """
                # Лёгкая броня
                Слот: Грудь
                Ячейки: ◆◆◆◆◆◆◆
            """.trimIndent(),
            notePath = "Ligmar Online/Предметы/Грудь/Лёгкая броня.md",
        )
        assertTrue("note fixture must claim sockets", note.gemSockets.total > 0)

        val ocr = ParsedItem(
            name = "Легкая броня",
            power = 85,
            slotLabel = "Грудь",
            slot = Slot.ARMOR,
            tier = ItemRank.III,
            quality = ItemQuality.EPIC,
            gemSockets = GemSockets.NONE,
            confidence = 1f,
        )
        val enriched = ParsedItemEnricher.enrich(ocr, note)
        assertEquals(GemSockets.NONE, enriched.gemSockets)
        assertEquals(0, enriched.gemSockets.total)
        assertEquals(0, enriched.gemSockets.empty)
    }

    private fun readFixture(path: String): String {
        val stream = javaClass.classLoader!!.getResourceAsStream(path)
            ?: error("Missing fixture $path")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
