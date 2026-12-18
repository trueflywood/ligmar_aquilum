package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StashParserTest {
    @Test
    fun stash_fixture_parses_items() {
        val markdown = readFixture("fixtures/ligmar/stash.md")
        val stash = StashParser.parse(markdown, "Ligmar Online/Тайник.md")
        assertEquals("Ligmar Online/Тайник.md", stash.notePath)
        assertEquals(4, stash.items.size)
        val dagger = stash.items.first { it.name.contains("Кинжал") }
        assertEquals(ItemQuality.EPIC, dagger.quality)
        assertEquals(ItemRank.III, dagger.rank)
        assertEquals(Slot.WEAPON, dagger.slotHint)
        assertTrue(stash.items.any { it.name == "Лом" && it.quantity == 40 })
        val amulet = stash.items.first { it.name.contains("Амулет") }
        assertEquals("амулет", amulet.itemType)
        assertEquals(null, amulet.reqLevel)
    }

    @Test
    fun stash_req_level_column_is_not_tier() {
        val md = """
            | Предмет | Качество | Уровень | Треб. уровень | Кол-во | Слот |
            | --- | --- | --- | ---: | ---: | --- |
            | [[Волшебный капюшон]] | Редкий | II | 7 | 1 | Голова |
            | [[Тяжелый шлем]] | Эпический | III | 16 | 1 | Голова |
        """.trimIndent()
        val stash = StashParser.parse(md, "Ligmar Online/Тайник.md")
        val hood = stash.items.first { it.name.contains("капюшон") }
        val helm = stash.items.first { it.name.contains("шлем") }
        assertEquals(ItemRank.II, hood.rank)
        assertEquals(7, hood.reqLevel)
        assertEquals("капюшон", hood.itemType)
        assertEquals(16, helm.reqLevel)
        assertEquals("шлем", helm.itemType)
    }

    private fun readFixture(path: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream(path)) {
            "fixture missing: $path"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
