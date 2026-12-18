package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterCardParserTest {
    @Test
    fun warrior_fixture_level_equipped_backpack() {
        val markdown = readFixture("fixtures/ligmar/warrior.md")
        val card = CharacterCardParser.parse(
            markdown = markdown,
            notePath = "Ligmar Online/Персонажи/Воин.md",
            fallbackName = "Воин",
        )

        assertEquals("Воин", card.name)
        assertEquals("Воин", card.role)
        assertEquals(47, card.level)

        // Критерий фазы 2: уровень, N надетых слотов, M строк рюкзака
        assertEquals(5, card.equipped.size)
        assertEquals(4, card.backpack.size)
        assertEquals(4, card.backpackUsed)
        assertEquals(20, card.backpackCapacity)
        assertEquals(false, card.isBackpackFull())

        val helmet = card.equipped.first { it.slot == Slot.HELMET }
        assertEquals("Шлем берсерка", helmet.name)
        assertEquals(ItemQuality.EPIC, helmet.quality)
        assertEquals(ItemRank.III, helmet.rank)
        assertEquals(2, helmet.sockets.empty)

        val weapon = card.equipped.first { it.slot == Slot.WEAPON }
        assertEquals("Двуручный меч бури", weapon.name)
        assertEquals(ItemQuality.LEGENDARY, weapon.quality)
        assertEquals(ItemRank.IV, weapon.rank)

        assertEquals(105, card.stats.totalOrBase("Сила"))
        assertTrue(card.backpack.any { it.name == "Плащ тумана" && it.quantity == 1 })
        assertTrue(card.backpack.any { it.name == "Хлам" && it.quantity == 12 })
    }

    @Test
    fun equipped_rank_from_uroven_column() {
        val md = """
            # Текущее состояние
            Уровень: 20
            ## Надетое
            | Слот | Предмет | Качество | Уровень |
            | --- | --- | --- | --- |
            | Шея | [[Подвеска защиты]] | Редкий | III |
            ## Рюкзак (20/20)
            | Предмет | Качество | Уровень | Кол-во |
            | --- | --- | --- | ---: |
            | [[Хлам]] | Обычный | I | 1 |
        """.trimIndent()
        val card = CharacterCardParser.parse(md, "x.md", "Тест")
        val neck = card.equipped.first { it.slot == Slot.AMULET || it.name.contains("Подвеска") }
        assertEquals(ItemQuality.RARE, neck.quality)
        assertEquals(ItemRank.III, neck.rank)
        assertEquals(20, card.backpackCapacity)
        assertEquals(20, card.backpackUsed)
        assertEquals(true, card.isBackpackFull())
    }

    @Test
    fun equipped_rank_from_quality_cell_when_uroven_empty() {
        val md = """
            # Текущее состояние
            Уровень: 15
            ## Надетое
            | Слот | Предмет | Качество | Ур |
            | --- | --- | --- | --- |
            | Шея | [[Подвеска защиты]] | Редкий IV | |
            ## Рюкзак (1/20)
            | Предмет | Качество | Кол-во |
            | --- | --- | ---: |
            | [[Хлам]] | Обычный I | 1 |
        """.trimIndent()
        val card = CharacterCardParser.parse(md, "x.md", "Тест")
        val neck = card.equipped.first { it.name.contains("Подвеска") }
        assertEquals(ItemQuality.RARE, neck.quality)
        assertEquals(ItemRank.IV, neck.rank)
        assertEquals(ItemRank.I, card.backpack.first().rank)
    }

    @Test
    fun backpack_req_level_and_item_type_from_name() {
        val md = """
            # Текущее состояние
            Уровень: 20
            ## Рюкзак (2/20)
            | Предмет | Качество | Уровень | Треб. уровень | Кол-во |
            | --- | --- | --- | ---: | ---: |
            | [[Подвеска защиты]] | Редкий | III | 15 | 1 |
            | [[Амулет уклонения]] | Эпический | IV | 26 | 1 |
        """.trimIndent()
        val card = CharacterCardParser.parse(md, "x.md", "Тест")
        val pendant = card.backpack.first { it.name.contains("Подвеска") }
        val amulet = card.backpack.first { it.name.contains("Амулет") }
        assertEquals(ItemRank.III, pendant.rank)
        assertEquals(15, pendant.reqLevel)
        assertEquals("подвеска", pendant.itemType)
        assertEquals(26, amulet.reqLevel)
        assertEquals("амулет", amulet.itemType)
    }

    @Test
    fun strips_html_comments_and_wiki_links() {
        val md = """
            # Текущее состояние
            Уровень: 10
            <!--q-table:noise-->
            ## Надетое
            | Слот | Предмет |
            | --- | --- |
            | Шлем | [[Папка/Шлем героя\|Шлем героя]] |
        """.trimIndent()
        val card = CharacterCardParser.parse(md, "x.md", "Тест")
        assertEquals(10, card.level)
        assertEquals(1, card.equipped.size)
        assertEquals("Шлем героя", card.equipped[0].name)
    }

    @Test
    fun equipped_power_from_mosh_column() {
        val md = """
            # Текущее состояние
            Уровень: 30
            ## Надетое
            | Слот | Предмет | Качество | Ранг | Мощь |
            | --- | --- | --- | --- | ---: |
            | Шлем | [[Шлем берсерка]] | Эпический | III | 120 |
        """.trimIndent()
        val card = CharacterCardParser.parse(md, "x.md", "Тест")
        val helmet = card.equipped.first { it.slot == Slot.HELMET }
        assertEquals(120, helmet.power)
        assertEquals(ItemRank.III, helmet.rank)
    }

    private fun readFixture(path: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream(path)) {
            "fixture missing: $path"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
