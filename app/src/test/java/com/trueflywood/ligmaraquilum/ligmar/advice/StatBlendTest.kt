package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.model.StatLine
import com.trueflywood.ligmaraquilum.ligmar.model.Stats
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatBlendTest {
    private val advisor = AdviceService()

    private val warrior = CharacterCard(
        name = "Воин",
        notePath = "Ligmar Online/Персонажи/Воин.md",
        role = "Воин",
        level = 40,
        stats = Stats(listOf(StatLine("Сила", total = 100))),
        equipped = listOf(
            EquippedItem(
                slot = Slot.WEAPON,
                name = "Меч бури",
                quality = ItemQuality.RARE,
                rank = ItemRank.III,
            ),
            EquippedItem(
                slot = Slot.ARMOR,
                name = "Кираса стража",
                quality = ItemQuality.EPIC,
                rank = ItemRank.III,
                stats = listOf(
                    ParsedStat("defense", "Защита", value = 40.0, kind = StatKind.BASE),
                    ParsedStat("resistance", "Сопротивление", value = 20.0, kind = StatKind.BASE),
                ),
            ),
        ),
    )

    @Test
    fun missing_peer_stats_keeps_quality_ladder_sell() {
        val item = ParsedItem(
            name = "Слабая кираса",
            slot = Slot.ARMOR,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 90.0, kind = StatKind.BASE),
                ParsedStat("resistance", "Сопротивление", value = 80.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val noStats = warrior.copy(
            equipped = warrior.equipped.map {
                if (it.slot == Slot.ARMOR) it.copy(stats = emptyList()) else it
            },
        )
        val advice = advisor.evaluateNewItem(
            item,
            AdviceContext(characters = listOf(noStats)),
        )
        assertEquals(
            "same quality/rank without peer stats stays on the ladder, got ${advice.first().verdict}",
            Verdict.SELL,
            advice.first().verdict,
        )
    }

    @Test
    fun better_valued_stats_same_quality_give_to_warrior() {
        val item = ParsedItem(
            name = "Кираса ярости",
            slot = Slot.ARMOR,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 90.0, kind = StatKind.BASE),
                ParsedStat("resistance", "Сопротивление", value = 70.0, kind = StatKind.BASE),
                ParsedStat("health", "Здоровье", value = 40.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(characters = listOf(warrior)),
        )
        val top = outcome.advice.first()
        assertTrue(
            "valued stat gain should upgrade, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.GIVE || top.verdict == Verdict.EQUIP,
        )
        assertEquals("Воин", top.whomOrWhere)
        assertTrue("why should show characteristic delta, got: ${top.why}", top.why.contains("Характеристики"))
        assertTrue("why should name Защита, got: ${top.why}", top.why.contains("Защита"))
        val place = outcome.placeDecisions.first { it.title == "Воин" }
        assertTrue(
            "place audit should include characteristic deltas, got: ${place.detail}",
            place.detail.contains("Характеристики") && place.detail.contains("Защита"),
        )
    }

    @Test
    fun worse_valued_stats_same_quality_sell() {
        val item = ParsedItem(
            name = "Кираса путника",
            slot = Slot.ARMOR,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 10.0, kind = StatKind.BASE),
                ParsedStat("resistance", "Сопротивление", value = 8.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val advice = advisor.evaluateNewItem(item, AdviceContext(characters = listOf(warrior)))
        assertEquals(Verdict.SELL, advice.first().verdict)
        assertTrue(
            "sell why should mention characteristic compare, got: ${advice.first().why}",
            advice.first().why.contains("Характеристики") ||
                advice.first().why.contains("Защита"),
        )
    }

    @Test
    fun backpack_peer_with_better_stats_blocks_keep() {
        val item = ParsedItem(
            name = "Кираса+",
            slot = Slot.ARMOR,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            gemSockets = GemSockets(total = 1, empty = 1),
            stats = listOf(
                ParsedStat("defense", "Защита", value = 42.0, kind = StatKind.BASE),
                ParsedStat("resistance", "Сопротивление", value = 22.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val card = warrior.copy(
            backpack = listOf(
                BackpackItem(
                    name = "Кираса запаса",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.III,
                    slotHint = Slot.ARMOR,
                    stats = listOf(
                        ParsedStat("defense", "Защита", value = 95.0, kind = StatKind.BASE),
                        ParsedStat("resistance", "Сопротивление", value = 80.0, kind = StatKind.BASE),
                    ),
                ),
            ),
        )
        val advice = advisor.evaluateNewItem(item, AdviceContext(characters = listOf(card)))
        assertTrue(
            "better backpack peer should block KEEP, got ${advice.map { it.verdict }}",
            advice.none { it.verdict == Verdict.KEEP },
        )
        assertTrue(
            advice.first().verdict == Verdict.SELL || advice.first().verdict == Verdict.DISASSEMBLE,
        )
    }

    @Test
    fun stash_peer_stats_mentioned_in_place_audit() {
        val item = ParsedItem(
            name = "Кираса ярости",
            slot = Slot.ARMOR,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 50.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val stash = Stash(
            notePath = "Ligmar Online/Тайник.md",
            items = listOf(
                StashItem(
                    name = "Кираса тайника",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.III,
                    slotHint = Slot.ARMOR,
                    stats = listOf(
                        ParsedStat("defense", "Защита", value = 30.0, kind = StatKind.BASE),
                    ),
                ),
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(characters = listOf(warrior), stash = stash),
        )
        val stashPlace = outcome.placeDecisions.first { it.title == "Тайник" }
        assertTrue(
            "stash audit should show characteristic delta, got: ${stashPlace.detail}",
            stashPlace.detail.contains("Характеристики") && stashPlace.detail.contains("Защита"),
        )
    }

    @Test
    fun note_stats_require_matching_quality_and_tier() {
        val md = """
            # Волшебные брюки
            | Качество | Ранг | Мощь |
            | --- | --- | ---: |
            | Эпический | III | 83 |
            | Редкий | III | 70 |
            ## Характеристики
            | Параметр | Значение |
            | --- | ---: |
            | Защита | 22 |
            | Сопротивление | 208 |
        """.trimIndent()
        val note = ItemNoteParser.parse(
            markdown = md,
            notePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
        )
        assertTrue(note.stats.isNotEmpty())
        assertTrue(
            ItemNoteParser.statsForPeer(note, ItemQuality.EPIC, ItemRank.III).isNotEmpty(),
        )
        assertTrue(
            ItemNoteParser.statsForPeer(note, ItemQuality.RARE, ItemRank.III).isEmpty(),
        )
    }

    @Test
    fun blend_falls_back_when_either_side_has_no_stats() {
        val profile = AdviceProfiles.WARRIOR_SWORD
        val stats = listOf(ParsedStat("defense", "Защита", value = 40.0, kind = StatKind.BASE))
        val fallback = StatBlend.scores(300, stats, 280, emptyList(), profile)
        assertFalse(fallback.blended)
        assertEquals(300, fallback.candidate)
        assertEquals(280, fallback.peer)
        val blended = StatBlend.scores(300, stats, 280, stats, profile)
        assertTrue(blended.blended)
        assertEquals(0, blended.delta - (300 - 280))
    }
}
