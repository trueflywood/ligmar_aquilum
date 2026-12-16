package com.trueflywood.ligmaraquilum.ligmar.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlueprintNoteParserTest {
    @Test
    fun parses_recorded_affixes_from_checkboxes_and_plus_lines() {
        val md = """
            # Чертёж: Шлем бури
            Предмет: Шлем бури
            Статус: открыт

            ## Аффиксы
            - [x] Мана
            - [ ] Сопротивление
            +12 Стелс
        """.trimIndent()
        val bp = BlueprintNoteParser.parse(md, "Ligmar Online/Библиотека/Шлем бури.md")
        assertFalse(bp.closed)
        assertEquals("Шлем бури", bp.relatedItemHint)
        assertTrue(bp.recordedAffixes.contains("Мана"))
        assertTrue(bp.recordedAffixes.contains("Сопротивление"))
        assertTrue(bp.recordedAffixes.contains("Стелс"))
    }
}
