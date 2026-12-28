package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.model.StatLine
import com.trueflywood.ligmaraquilum.ligmar.model.Stats
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.vision.FixtureImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Вырост вещи своего сета при нехватке характеристики. */
class StatGrowthAdviceTest {
    private val warrior = card("fixtures/ligmar/warrior-fists.md", "Воин")
    private val guardian = card("fixtures/ligmar/guardian.md", "Страж")
    private val mage = CharacterCard(
        name = "Маг(PvE)",
        notePath = "Ligmar Online/Персонажи/Маг(PvE).md",
        role = "Маг",
        level = 24,
        stats = Stats(listOf(StatLine("Сила", base = 31), StatLine("Ловкость", base = 8))),
        equipped = listOf(
            EquippedItem(
                slot = Slot.GLOVES,
                name = "Волшебные перчатки",
                quality = ItemQuality.EPIC,
                rank = ItemRank.III,
                power = 83,
                stats = stats("Защита: 12, Сопротивление: 112, +47 Мана"),
            ),
        ),
    )

    private val gloves = ParsedItem(
        name = "Тяжёлые рукавицы",
        slot = Slot.GLOVES,
        slotLabel = "Руки",
        quality = ItemQuality.EPIC,
        tier = ItemRank.IV,
        power = 193,
        gemSockets = GemSockets(total = 1, empty = 1),
        stats = stats("Защита: 168, Сопротивление: 70, +18 Уклонение [15-38], +20 Здоровье [20-50]"),
        requirements = ParsedRequirements(world = ItemRank.I, level = 24, strength = 64, agility = 17),
    )

    @Test
    fun heavy_gloves_go_to_stash_for_guardian() {
        assertEquals(2, gloves.stats.count { it.kind == StatKind.AFFIX })

        val advice = advise(gloves, mage, warrior, guardian)
        assertEquals(advice.why, Verdict.STASH, advice.verdict)
        assertEquals("Тайник", advice.whomOrWhere)
        assertTrue(advice.why, advice.why.contains("не хватает 8") && advice.why.contains("Страж"))
        assertTrue(advice.why, advice.why.contains("Сила 20 из 64"))
    }

    @Test
    fun near_level_gap_with_missing_stat_goes_to_backpack() {
        val advice = advise(gloves, guardian.copy(level = 22))
        assertEquals(advice.why, Verdict.GIVE, advice.verdict)
        assertEquals("Страж", advice.whomOrWhere)
        assertTrue(advice.why, advice.why.contains("Сила 20 из 64"))
    }

    @Test
    fun met_level_with_missing_stat_goes_to_backpack() {
        val advice = advise(gloves, guardian.copy(level = 24))
        assertEquals(advice.why, Verdict.GIVE, advice.verdict)
        assertEquals("Страж", advice.whomOrWhere)
        assertTrue(advice.why, advice.why.contains("Сила 20 из 64"))
    }

    @Test
    fun foreign_set_or_class_is_not_kept() {
        assertEquals(Verdict.DISASSEMBLE, advise(gloves, mage.copy(level = 16)).verdict)
        val classed = gloves.copy(requirements = gloves.requirements.copy(classes = listOf("Воин")))
        assertEquals(Verdict.DISASSEMBLE, advise(classed, guardian).verdict)
    }

    @Test
    fun unknown_stat_is_not_kept() {
        val blank = guardian.copy(stats = Stats(listOf(StatLine("Ловкость", base = 20))))
        assertEquals(Verdict.DISASSEMBLE, advise(gloves, blank).verdict)
    }

    @Test
    fun better_reserve_of_same_level_still_disassembles() {
        val peer = BackpackItem(
            name = "Тяжёлые рукавицы",
            quality = ItemQuality.EPIC,
            rank = ItemRank.IV,
            slotHint = Slot.GLOVES,
            reqLevel = 24,
            power = 200,
            stats = stats("Защита: 168, Сопротивление: 70, +50 Здоровье"),
        )
        assertEquals(Verdict.DISASSEMBLE, advise(gloves, guardian.copy(backpack = listOf(peer))).verdict)
    }

    @Test
    fun level_only_growth_is_preferred() {
        val ready = warrior.copy(level = 23, equipped = guardian.equipped, backpack = emptyList())
        val advice = advise(gloves, guardian, ready)
        assertEquals(advice.why, "Воин", advice.whomOrWhere)
    }

    private fun advise(item: ParsedItem, vararg cards: CharacterCard): Advice =
        AdviceService().evaluateNewItem(
            item,
            AdviceContext(
                characters = cards.toList(),
                blueprints = listOf(
                    BlueprintRef(
                        name = "Чертёж: Тяжёлые рукавицы",
                        notePath = "Ligmar Online/Библиотека/Чертёж: Тяжёлые рукавицы.md",
                        relatedItemHint = "Тяжёлые рукавицы",
                        recordedAffixes = listOf("Уклонение"),
                    ),
                ),
                selectedCharacter = "Маг",
            ),
        ).first()

    private fun stats(cell: String) = ItemNoteParser.parseStatCell(cell).stats

    private fun card(path: String, name: String): CharacterCard = CharacterCardParser.parse(
        FixtureImages.loadText(path),
        "Ligmar Online/Персонажи/$name.md",
        name,
    )
}
