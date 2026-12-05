package com.trueflywood.ligmaraquilum.ligmar.model

import org.junit.Assert.assertEquals
import org.junit.Test

class EnumsTest {
    @Test
    fun quality_and_rank_parse() {
        assertEquals(ItemQuality.LEGENDARY, ItemQuality.parse("Легендарный"))
        assertEquals(ItemQuality.EPIC, ItemQuality.parse("эпик"))
        assertEquals(ItemRank.IV, ItemRank.parse("IV"))
        assertEquals(ItemRank.II, ItemRank.parse("2"))
        assertEquals(Slot.HELMET, Slot.parse("Шлем"))
        assertEquals(2, GemSockets.parse("◆◆").empty)
        assertEquals(1, GemSockets.parse("1/3").filled)
    }
}
