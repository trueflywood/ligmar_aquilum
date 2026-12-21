package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/**
 * Лог одного прогона совета: кандидат с Заметностью, пустые статы кулона,
 * подсказка сравнения с подвеской Стража.
 */
class AdviceRunLogTest {
    private val advisor = AdviceService()

    @Test
    fun kulon_freeform_stats_appear_in_advice_log() {
        val candidate = pendantCandidate()
        val kulonNote = ItemNoteParser.parse(
            markdown = """
                # Кулон сопротивления
                Качество: Редкий
                Уровень: I
                Мощь: 2, Сопротивление: 2, +2
                Меткость [2 - 4]
            """.trimIndent(),
            notePath = "Ligmar Online/Предметы/Шея/Кулон сопротивления.md",
        )
        val kulonStats = ItemNoteParser.statsForPeer(kulonNote, ItemQuality.RARE, ItemRank.I)
        val guardianNote = ItemNoteParser.parse(
            markdown = """
                # Подвеска защиты
                Качество: Редкий
                Уровень: III
            """.trimIndent(),
            notePath = "Ligmar Online/Предметы/Шея/Подвеска защиты.md",
        )
        val context = sixCharacterContext(
            priestNeck = EquippedItem(
                slot = Slot.AMULET,
                name = "Кулон сопротивления",
                quality = ItemQuality.RARE,
                rank = ItemRank.I,
                power = kulonNote.power,
                stats = kulonStats,
            ),
            guardianNeck = EquippedItem(
                slot = Slot.AMULET,
                name = "Подвеска защиты",
                quality = ItemQuality.RARE,
                rank = ItemRank.III,
                power = 57,
            ),
            traces = listOf(
                PeerNoteTrace.lookup(
                    place = "equipped",
                    characterName = "Жрец",
                    itemName = "Кулон сопротивления",
                    quality = ItemQuality.RARE,
                    rank = ItemRank.I,
                    noteFound = true,
                    notePath = kulonNote.notePath,
                    note = kulonNote,
                    appliedPower = kulonNote.power,
                    appliedStats = kulonStats,
                    statsAlreadyOnItem = false,
                ),
                PeerNoteTrace.lookup(
                    place = "equipped",
                    characterName = "Страж",
                    itemName = "Подвеска защиты",
                    quality = ItemQuality.RARE,
                    rank = ItemRank.III,
                    noteFound = true,
                    notePath = guardianNote.notePath,
                    note = guardianNote,
                    appliedPower = null,
                    appliedStats = emptyList(),
                    statsAlreadyOnItem = false,
                ),
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(candidate, context)
        val log = AdviceRunLog.format(
            appVersion = "0.1.68",
            runs = listOf(AdviceRunLog.Run(candidate, outcome, context)),
            recordedAt = Instant.parse("2026-12-21T10:00:00Z"),
        )

        assertTrue(kulonStats.any { it.label.contains("Сопротивление") })
        assertTrue(kulonStats.any { it.label.contains("Меткость") })
        assertTrue(log.contains("версия: 0.1.68"))
        assertTrue(log.contains("имя: Подвеска защиты"))
        assertTrue(log.contains("слот: Амулет"))
        assertTrue(log.contains("тип: подвеска"))
        assertTrue(log.contains("качество: Редкий"))
        assertTrue(log.contains("уровень: III"))
        assertTrue(log.contains("мощь: 56"))
        assertTrue(log.contains("Заметность: есть (5)"))
        assertTrue(log.contains("уровень 15"))
        assertTrue(log.contains("мест: 13"))
        assertTrue(log.contains("[1/13] надето · Воин"))
        assertTrue(log.contains("надето · Жрец"))
        assertTrue(log.contains("имя: Кулон сопротивления"))
        assertTrue(log.contains("путь заметки: Ligmar Online/Предметы/Шея/Кулон сопротивления.md"))
        assertTrue(log.contains("мощь применена: 2"))
        val priestBlock = log.substringAfter("надето · Жрец").substringBefore("рюкзак · Жрец")
        assertTrue(priestBlock.contains("Сопротивление"))
        assertTrue(priestBlock.contains("Меткость"))
        assertFalse(priestBlock.contains("(пусто)"))
        assertFalse(priestBlock.contains("почему статы пустые"))
        assertTrue(priestBlock.contains("тело заметки:"))
        assertTrue(priestBlock.contains("| Мощь: 2, Сопротивление: 2, +2"))
        assertTrue(priestBlock.contains("| Меткость [2 - 4]"))
        assertTrue(log.contains("надето · Страж"))
        assertTrue(log.contains("имя: Подвеска защиты"))
        assertTrue(log.contains("почему статы пустые: нет статов в заметке"))
        val guardianBlock = log.substringAfter("надето · Страж").substringBefore("рюкзак · Страж")
        assertTrue(guardianBlock.contains("тело заметки:"))
        assertTrue(guardianBlock.contains("| # Подвеска защиты"))
        assertFalse(guardianBlock.contains("Защита"))
        assertTrue(log.contains("[13/13] тайник"))
        assertTrue(log.contains("почему: ${outcome.advice.first().why}"))
        assertTrue(
            "hint should stay when guardian pendant stats are unknown, got ${outcome.comparisonHint}",
            !outcome.comparisonHint.isNullOrBlank(),
        )
        assertTrue(log.contains("наличие Заметности неизвестно — правило не применялось"))
        assertTrue(log.contains("подсказка сравнения показана: да"))
        assertTrue(log.contains("подсказка против: «Подвеска защиты» (надето у Страж)"))
        assertTrue(log.contains("рюкзак · Воин"))
        assertTrue(log.contains("--- разбор тайника ---"))
        assertTrue(log.contains("путь заметки: Ligmar Online/Тайник.md"))
        assertTrue(log.contains("заметка найдена: да"))
        assertTrue(log.contains("таблица: "))
        assertTrue(log.contains("вещь: нет"))
    }

    @Test
    fun stash_contents_rows_appear_in_advice_log() {
        val stash = StashParser.parse(
            markdown = """
                # Тайник
                Заметка склада аккаунта.

                ## Содержимое
                | Предмет | Качество | Уровень | Слот | Параметры |
                | --- | --- | --- | --- | --- |
                | Тяжёлый шлем | Эпический | IV | Голова | Здоровье: 64, Защита: 36 |
            """.trimIndent(),
            notePath = "Ligmar Online/Тайник.md",
        )
        val candidate = pendantCandidate()
        val context = sixCharacterContext(
            priestNeck = EquippedItem(
                slot = Slot.AMULET,
                name = "Кулон сопротивления",
                quality = ItemQuality.RARE,
                rank = ItemRank.I,
            ),
            guardianNeck = EquippedItem(
                slot = Slot.AMULET,
                name = "Подвеска защиты",
                quality = ItemQuality.RARE,
                rank = ItemRank.III,
            ),
            traces = emptyList(),
        ).copy(stash = stash)
        val outcome = advisor.evaluateNewItemOutcome(candidate, context)
        val log = AdviceRunLog.format(
            appVersion = "0.1.72",
            runs = listOf(AdviceRunLog.Run(candidate, outcome, context)),
            recordedAt = Instant.parse("2026-12-21T20:56:00Z"),
        )
        val stashBlock = log.substringAfter("--- разбор тайника ---").substringBefore("--- места ---")
        assertTrue(stashBlock.contains("путь заметки: Ligmar Online/Тайник.md"))
        assertTrue(stashBlock.contains("заметка найдена: да"))
        assertTrue(stashBlock.contains("таблица: Содержимое"))
        assertTrue(stashBlock.contains("имя: Тяжёлый шлем"))
        assertTrue(stashBlock.contains("качество: Эпический"))
        assertTrue(stashBlock.contains("уровень: IV"))
        assertTrue(stashBlock.contains("слот: Шлем"))
        assertTrue(stashBlock.contains("Здоровье 64"))
        assertTrue(stashBlock.contains("Защита 36"))
        assertFalse(stashBlock.contains("пир"))
    }

    @Test
    fun empty_stats_reasons_distinguish_missing_table_and_mismatch() {
        val missing = PeerNoteTrace.lookup(
            place = "equipped",
            characterName = "Жрец",
            itemName = "Кулон сопротивления",
            quality = ItemQuality.RARE,
            rank = ItemRank.I,
            noteFound = false,
            notePath = null,
            note = null,
            appliedPower = null,
            appliedStats = emptyList(),
            statsAlreadyOnItem = false,
        )
        assertEquals(PeerNoteTrace.EmptyStatsReason.NOTE_MISSING, missing.emptyStatsReason)

        val noTable = PeerNoteTrace.lookup(
            place = "equipped",
            characterName = "Жрец",
            itemName = "Кулон сопротивления",
            quality = ItemQuality.RARE,
            rank = ItemRank.I,
            noteFound = true,
            notePath = "Ligmar Online/Предметы/Шея/Кулон сопротивления.md",
            note = ItemNoteParser.parse(
                markdown = "# Кулон сопротивления\nКачество: Редкий\nУровень: I\n",
                notePath = "Ligmar Online/Предметы/Шея/Кулон сопротивления.md",
            ),
            appliedPower = 2,
            appliedStats = emptyList(),
            statsAlreadyOnItem = false,
        )
        assertEquals(PeerNoteTrace.EmptyStatsReason.NO_STATS_TABLE, noTable.emptyStatsReason)
        assertEquals(null, noTable.qualityTierMatch)

        val mismatchNote = ItemNoteParser.parse(
            markdown = """
                # Подвеска защиты
                Качество: Эпический
                Уровень: III
                ## Характеристики
                | Параметр | Значение |
                | --- | ---: |
                | Защита | 34 |
            """.trimIndent(),
            notePath = "Ligmar Online/Предметы/Шея/Подвеска защиты.md",
        )
        val mismatch = PeerNoteTrace.lookup(
            place = "equipped",
            characterName = "Страж",
            itemName = "Подвеска защиты",
            quality = ItemQuality.RARE,
            rank = ItemRank.III,
            noteFound = true,
            notePath = mismatchNote.notePath,
            note = mismatchNote,
            appliedPower = null,
            appliedStats = emptyList(),
            statsAlreadyOnItem = false,
        )
        assertTrue(mismatchNote.stats.isNotEmpty())
        assertEquals(false, mismatch.qualityTierMatch)
        assertEquals(PeerNoteTrace.EmptyStatsReason.QUALITY_TIER_MISMATCH, mismatch.emptyStatsReason)
    }

    @Test
    fun store_writes_last_log_file() {
        val root = File.createTempFile("advice-log", "dir").apply {
            delete()
            mkdirs()
        }
        try {
            val written = AdviceRunLogStore.write(root, "версия: 0.1.68\n")
            assertEquals("ligmar-advice-log.txt", written.name)
            assertEquals("версия: 0.1.68\n", AdviceRunLogStore.read(root))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun pendantCandidate(): ParsedItem = ParsedItem(
        name = "Подвеска защиты",
        slot = Slot.AMULET,
        quality = ItemQuality.RARE,
        tier = ItemRank.III,
        power = 56,
        stats = listOf(
            ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
            ParsedStat("health", "Здоровье", value = 27.0, kind = StatKind.AFFIX),
            ParsedStat("visibility", "Заметность", value = 5.0, kind = StatKind.AFFIX),
        ),
        requirements = ParsedRequirements(world = ItemRank.I, level = 15),
        aquilumNotePath = "Ligmar Online/Предметы/Шея/Подвеска защиты.md",
    )

    private fun sixCharacterContext(
        priestNeck: EquippedItem,
        guardianNeck: EquippedItem,
        traces: List<PeerNoteTrace>,
    ): AdviceContext {
        fun card(name: String, neck: EquippedItem) = CharacterCard(
            name = name,
            notePath = "Ligmar Online/Персонажи/$name.md",
            role = name,
            level = 40,
            equipped = listOf(neck),
        )
        val filledNeck = EquippedItem(
            slot = Slot.AMULET,
            name = "Амулет силы",
            quality = ItemQuality.EPIC,
            rank = ItemRank.III,
            power = 80,
        )
        return AdviceContext(
            characters = listOf(
                card("Воин", filledNeck),
                card("Лучник", filledNeck),
                card("Маг", filledNeck),
                card("Убийца", filledNeck),
                card("Жрец", priestNeck),
                card("Страж", guardianNeck),
            ),
            stash = Stash(notePath = "Ligmar Online/Тайник.md"),
            peerNoteTraces = traces,
        )
    }
}
