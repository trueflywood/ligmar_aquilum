package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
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
    fun parsesKulonFreeformSnippetIntoPeerStatsAndPower() {
        val md = readFixture("fixtures/ligmar/items/kulon-soprotivleniya.md")
        val note = ItemNoteParser.parse(
            markdown = md,
            notePath = "Ligmar Online/Предметы/Шея/Кулон сопротивления.md",
        )

        assertEquals("Кулон сопротивления", note.name)
        assertEquals(md, note.sourceMarkdown)
        assertEquals(2, note.power)
        assertEquals(ItemQuality.UNKNOWN, note.quality)
        assertEquals(ItemRank.UNKNOWN, note.tier)

        val resistance = note.stats.first { it.label.contains("Сопротивление", ignoreCase = true) }
        assertEquals(2.0, resistance.value!!, 0.0)
        assertEquals(StatKind.BASE, resistance.kind)

        val accuracy = note.stats.first { it.label.contains("Меткость", ignoreCase = true) }
        assertEquals(2.0, accuracy.value!!, 0.0)
        assertEquals(2.0, accuracy.rangeMin!!, 0.0)
        assertEquals(4.0, accuracy.rangeMax!!, 0.0)
        assertEquals(StatKind.AFFIX, accuracy.kind)

        val peer = ItemNoteParser.statsForPeer(note, ItemQuality.RARE, ItemRank.I)
        assertEquals(note.stats, peer)
    }

    @Test
    fun tableNoteStillParsesWhenFreeformIsAbsent() {
        val md = readFixture("fixtures/ligmar/items/volshebnye-bryuki.md")
        val note = ItemNoteParser.parse(
            markdown = md,
            notePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
        )
        assertEquals(83, note.power)
        assertTrue(note.stats.any { it.label.contains("Защита", ignoreCase = true) && it.value == 22.0 })
        assertTrue(note.stats.any { it.label.contains("Сопротивление", ignoreCase = true) && it.value == 208.0 })
        assertTrue(
            ItemNoteParser.statsForPeer(note, ItemQuality.EPIC, ItemRank.III).isNotEmpty(),
        )
        assertTrue(
            ItemNoteParser.statsForPeer(note, ItemQuality.RARE, ItemRank.III).isEmpty(),
        )
    }

    @Test
    fun unknownQualityTierStillAppliesFreeformStats() {
        val note = ItemNoteParser.parse(
            markdown = """
                # Кулон сопротивления
                Мощь: 2, Сопротивление: 2, +2
                Меткость [2 - 4]
            """.trimIndent(),
            notePath = "Ligmar Online/Предметы/Шея/Кулон сопротивления.md",
        )
        assertEquals(ItemQuality.UNKNOWN, note.quality)
        assertEquals(ItemRank.UNKNOWN, note.tier)
        assertTrue(note.stats.isNotEmpty())
        assertEquals(
            note.stats,
            ItemNoteParser.statsForPeer(note, ItemQuality.RARE, ItemRank.I),
        )
    }

    @Test
    fun catalogVariantRowsAreNotAWornRareIiiPendant() {
        val note = ItemNoteParser.parse(
            markdown = readFixture("fixtures/ligmar/items/podveska-zaschity-variants.md"),
            notePath = "Ligmar Online/Предметы/Шея/Подвеска защиты.md",
        )
        val rareIii = note.variants.filter {
            it.quality == ItemQuality.RARE && it.tier == ItemRank.III
        }
        assertEquals(2, rareIii.size)
        assertTrue(rareIii.any { it.label.contains("здоровье") && it.power == 56 })
        assertTrue(rareIii.any { it.label.contains("уклонение") && it.power == 54 })
        assertTrue(ItemNoteParser.statsForPeer(note, ItemQuality.RARE, ItemRank.III).isEmpty())
        assertEquals(null, ItemNoteParser.powerForPeer(note, ItemQuality.RARE, ItemRank.III))
        assertEquals(null, ItemNoteParser.pickVariant(note, ItemQuality.RARE, ItemRank.III))
    }

    @Test
    fun catalogKulonRareIRowParsesButDoesNotStandInForThePageRoll() {
        val note = ItemNoteParser.parse(
            markdown = readFixture("fixtures/ligmar/items/kulon-soprotivleniya-variants.md"),
            notePath = "Ligmar Online/Предметы/Шея/Кулон сопротивления.md",
        )
        val rareI = note.variants.single { it.quality == ItemQuality.RARE && it.tier == ItemRank.I }
        assertEquals(2, rareI.power)
        assertTrue(rareI.stats.any { it.label.contains("Сопротивление") })
        assertTrue(rareI.stats.any { it.label.contains("Меткость") })
        // Надетый и рюкзачный ролл читаются со страницы персонажа, не из этой строки.
        assertTrue(note.stats.isEmpty())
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
