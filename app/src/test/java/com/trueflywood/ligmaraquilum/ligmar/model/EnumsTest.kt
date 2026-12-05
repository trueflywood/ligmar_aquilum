package com.trueflywood.ligmaraquilum.ligmar.model

import org.junit.Assert.assertEquals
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
        assertEquals(Slot.HELMET, Slot.parse("Шлем"))
        assertEquals(Slot.HELMET, Slot.parse("Голова"))
        assertEquals(Slot.POTION, Slot.parse("Зелье"))
        assertEquals(Slot.AMULET, Slot.parse("Шея"))
        assertEquals(2, GemSockets.parse("◆◆").empty)
        assertEquals(1, GemSockets.parse("1/3").filled)
    }
}
