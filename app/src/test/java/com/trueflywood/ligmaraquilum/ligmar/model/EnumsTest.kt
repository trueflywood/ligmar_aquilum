package com.trueflywood.ligmaraquilum.ligmar.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnumsTest {
    @Test
    fun quality_and_rank_parse() {
        assertEquals(ItemQuality.LEGENDARY, ItemQuality.parse("Легендарный"))
        assertEquals(ItemQuality.EPIC, ItemQuality.parse("эпик"))
        assertEquals(ItemQuality.COMMON, ItemQuality.parse("Обыкновенный"))
        assertEquals(ItemQuality.COMMON, ItemQuality.parse("Обычный"))
        assertEquals(ItemRank.IV, ItemRank.parse("IV"))
        assertEquals(ItemRank.II, ItemRank.parse("2"))
        assertEquals(ItemRank.VIII, ItemRank.parse("VIII"))
        assertEquals(ItemRank.IV, ItemRank.parse("IV уровень — Редкий"))
        assertEquals(ItemRank.III, ItemRank.parse("Редкий III"))
        assertEquals(ItemRank.II, ItemRank.parse("ур. II"))
        assertEquals(ItemRank.UNKNOWN, ItemRank.parse("30"))
        assertEquals(ItemRank.III, ItemRank.firstParsed("", "Редкий III"))
        assertEquals(
            ItemRank.IV,
            ItemRank.fromTableRaw(mapOf("Уровень" to "IV", "Качество" to "Редкий")),
        )
        assertEquals(Slot.HELMET, Slot.parse("Шлем"))
        assertEquals(Slot.HELMET, Slot.parse("Голова"))
        assertEquals(Slot.POTION, Slot.parse("Зелье"))
        assertEquals(Slot.AMULET, Slot.parse("Шея"))
        assertEquals("капюшон", ItemType.key("Волшебный капюшон"))
        assertEquals("шлем", ItemType.key("Тяжелый шлем", "Шлем"))
        assertEquals("подвеска", ItemType.key("Подвеска защиты"))
        assertEquals("амулет", ItemType.key("Амулет уклонения"))
        assertTrue(ItemType.key("Подвеска защиты") != ItemType.key("Амулет уклонения"))
        assertTrue(ItemType.key("Волшебный капюшон") != ItemType.key("Тяжелый шлем"))
        assertEquals(2, GemSockets.parse("◆◆").empty)
        assertEquals(1, GemSockets.parse("1/3").filled)
        assertEquals(GemSockets.MAX_TOTAL, GemSockets.parse("7 пустых").total)
        assertEquals(GemSockets.MAX_TOTAL, GemSockets.parse("7 пустых").empty)
        assertEquals(GemSockets.MAX_TOTAL, GemSockets.of(total = 7, empty = 7).total)
        assertEquals(0, GemSockets.of(total = 0, empty = 0).total)
    }
}
