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
        assertEquals(true, stash.noteFound)
        assertEquals("Тайник", stash.tableName)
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
    fun stash_row_stats_come_from_stash_note_table() {
        val md = """
            # Тайник
            | Предмет | Качество | Кол-во | Слот | Параметры |
            | --- | --- | ---: | --- | --- |
            | [[Кулон сопротивления]] | Редкий I | 1 | Шея | Мощь: 2, Сопротивление: 2, +2<br>Меткость [2 - 4] |
        """.trimIndent()
        val stash = StashParser.parse(md, "Ligmar Online/Тайник.md")
        val kulon = stash.items.single()
        assertEquals("Кулон сопротивления", kulon.name)
        assertEquals(ItemQuality.RARE, kulon.quality)
        assertEquals(ItemRank.I, kulon.rank)
        assertTrue(kulon.stats.any { it.label.contains("Сопротивление") && it.value == 2.0 })
        assertTrue(kulon.stats.any { it.label.contains("Меткость") })
    }

    @Test
    fun contents_heading_is_read_even_when_stash_intro_is_not_empty() {
        val md = """
            # Тайник
            Заметка склада аккаунта.

            ## Содержимое
            | Предмет | Качество | Уровень | Слот | Параметры |
            | --- | --- | --- | --- | --- |
            | [[Тяжёлый шлем]] | Эпический | IV | Голова | Здоровье: 64, Защита: 36, Уклонение: 29, Сопротивление: 67 |
        """.trimIndent()
        val stash = StashParser.parse(md, "Ligmar Online/Тайник.md")
        assertEquals("Содержимое", stash.tableName)
        val helm = stash.items.single()
        assertEquals("Тяжёлый шлем", helm.name)
        assertEquals(ItemQuality.EPIC, helm.quality)
        assertEquals(ItemRank.IV, helm.rank)
        assertEquals(Slot.HELMET, helm.slotHint)
        assertTrue(helm.stats.any { it.label.contains("Защита") && it.value == 36.0 })
        assertTrue(helm.stats.any { it.label.contains("Сопротивление") && it.value == 67.0 })
    }

    @Test
    fun contents_label_is_read_without_a_heading() {
        val md = """
            # Тайник
            Коротко о складе.

            **Содержимое**
            | Предмет | Качество | Уровень | Слот | Параметры |
            | --- | --- | --- | --- | --- |
            | Тяжёлый шлем | Эпический | IV | Голова | Здоровье: 64 |
        """.trimIndent()
        val stash = StashParser.parse(md, "Ligmar Online/Тайник.md")
        assertEquals("Содержимое", stash.tableName)
        assertEquals("Тяжёлый шлем", stash.items.single().name)
        assertEquals(ItemRank.IV, stash.items.single().rank)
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
