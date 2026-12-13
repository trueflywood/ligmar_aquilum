package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemNoteParserTest {
    @Test
    fun parsesVolshebnyeBryukiFixture() {
        val md = readFixture("fixtures/ligmar/items/volshebnye-bryuki.md")
        val note = ItemNoteParser.parse(
            markdown = md,
            notePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
        )

        assertEquals("Волшебные брюки", note.name)
        assertEquals(Slot.PANTS, note.slot)
        assertEquals("Ноги", note.slotLabel)
        assertEquals("Штаны", note.kind)
        assertEquals(3, note.variants.size)
        assertEquals(ItemQuality.EPIC, note.quality)
        assertEquals(ItemRank.III, note.tier)
        assertEquals(83, note.power)
        assertTrue(note.stats.any { it.label.contains("Защита", ignoreCase = true) })
        assertTrue(note.stats.any { it.label.contains("Сопротивление", ignoreCase = true) })
        assertEquals(ItemRank.I, note.requirements.world)
        assertEquals(16, note.requirements.level)
        assertEquals(11, note.requirements.strength)
        assertEquals(23, note.requirements.intellect)
        assertEquals(3, note.gemSockets.total)
        assertEquals(3, note.gemSockets.empty)
    }

    @Test
    fun slotFromPathUsesFolder() {
        assertEquals(
            Slot.WEAPON,
            ItemNoteParser.slotFromPath("Ligmar Online/Предметы/Оружие/Кинжал тени.md"),
        )
        assertEquals(
            Slot.HELMET,
            ItemNoteParser.slotFromPath("Ligmar Online/Предметы/Шлем/Шлем берсерка.md"),
        )
        assertEquals(
            Slot.GLOVES,
            ItemNoteParser.slotFromPath("Ligmar Online/Предметы/Руки/Тяжёлые рукавицы.md"),
        )
        assertEquals(
            "Руки",
            ItemNoteParser.folderSlotLabel("Ligmar Online/Предметы/Руки/Тяжёлые рукавицы.md"),
        )
    }

    @Test
    fun pickVariantMatchesQualityAndTier() {
        val md = readFixture("fixtures/ligmar/items/volshebnye-bryuki.md")
        val note = ItemNoteParser.parse(
            markdown = md,
            notePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
        )
        val v = ItemNoteParser.pickVariant(note, ItemQuality.EPIC, ItemRank.IV)
        assertNotNull(v)
        assertEquals(95, v!!.power)
        assertEquals(ItemRank.IV, v.tier)
    }

    @Test
    fun parsesLabeledStubHelmet() {
        val md = readFixture("fixtures/ligmar/items/shlem-berserka.md")
        val note = ItemNoteParser.parse(
            markdown = md,
            notePath = "Ligmar Online/Предметы/Шлем/Шлем берсерка.md",
        )
        assertEquals("Шлем берсерка", note.name)
        assertEquals(Slot.HELMET, note.slot)
        assertEquals(ItemQuality.EPIC, note.quality)
        assertEquals(ItemRank.III, note.tier)
        assertEquals(120, note.power)
        assertEquals(listOf("Воин"), note.requirements.classes)
    }

    private fun readFixture(path: String): String {
        val stream = javaClass.classLoader!!.getResourceAsStream(path)
            ?: error("Missing fixture $path")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
