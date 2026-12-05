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
    }

    private fun readFixture(path: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream(path)) {
            "fixture missing: $path"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
