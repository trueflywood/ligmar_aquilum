package com.trueflywood.ligmaraquilum.ligmar.advice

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
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import com.trueflywood.ligmaraquilum.ligmar.vision.FixtureImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Близкий вырост выбирается раньше дальнего; снижение требований усиливает вещь. */
class NearGrowthAdviceTest {
    private val boots = ParsedItem(
        name = "Волшебные башмаки",
        slot = Slot.BOOTS,
        slotLabel = "Ступни",
        kind = "башмаки",
        quality = ItemQuality.EPIC,
        tier = ItemRank.IV,
        power = 205,
        stats = stats("Защита: 26, Сопротивление: 244, +22 Защита, +22 Уклонение, +2 Живучесть"),
        requirements = ParsedRequirements(world = ItemRank.I, level = 26, strength = 18, intellect = 44),
    )

    private val mage = card(
        "Маг(PvE)", "Маг", level = 24, strength = 31, intellect = 74,
        worn = worn(84, "+18 Защита, +9 Уклонение, +1 Скрытность"),
    )
    private val priest = card(
        "Жрец", "Жрец", level = 18, strength = 22, intellect = 57,
        worn = worn(87, "+22 Защита, +15 Уклонение, -16% Требования"),
    )

    /** С пустой ячейкой на надетых башмаках прирост Мага меньше, чем у Жреца. */
    private val weakerMage = mage.copy(
        equipped = listOf(mage.equipped.single().copy(sockets = GemSockets.of(1, 1))),
    )

    private val stash = StashParser.parse(
        FixtureImages.loadText("fixtures/ligmar/stash-live.md"),
        "Ligmar Online/Тайник.md",
    )

    @Test
    fun log18_boots_stay_with_mage() {
        val advice = advise(mage, priest)
        assertEquals(advice.why, Verdict.KEEP, advice.verdict)
        assertEquals("Маг(PvE)", advice.whomOrWhere)
        assertTrue(advice.why, advice.why.contains("не хватает 2"))
    }

    @Test
    fun near_growth_beats_far_growth_with_larger_gain() {
        assertTrue(gain(priest) > gain(weakerMage))
        for (level in 24..25) {
            val advice = advise(priest, weakerMage.copy(level = level))
            assertEquals(advice.why, Verdict.KEEP, advice.verdict)
            assertEquals("Маг(PvE)", advice.whomOrWhere)
        }
    }

    @Test
    fun several_near_candidates_keep_largest_gain() {
        val advice = advise(weakerMage.copy(level = 25), priest.copy(level = 24))
        assertEquals(advice.why, "Жрец", advice.whomOrWhere)
    }

    @Test
    fun without_near_candidates_largest_gain_wins() {
        val advice = advise(weakerMage.copy(level = 23), priest)
        assertEquals(advice.why, Verdict.STASH, advice.verdict)
        assertTrue(advice.why, advice.why.contains("лучший fit: Жрец"))
    }

    @Test
    fun stat_growth_also_prefers_near_candidate() {
        val farPriest = priest.copy(stats = heroStats(22, 40))
        for (level in listOf(24, 26)) {
            val advice = advise(farPriest, weakerMage.copy(level = level, stats = heroStats(31, 40)))
            assertEquals(advice.why, "Маг(PvE)", advice.whomOrWhere)
            assertTrue(advice.why, advice.why.contains("Интеллект 40 из 44"))
        }
    }

    @Test
    fun far_level_only_growth_still_precedes_near_stat_growth() {
        val advice = advise(mage.copy(stats = heroStats(31, 40)), priest)
        assertEquals(advice.why, Verdict.STASH, advice.verdict)
        assertTrue(advice.why, advice.why.contains("лучший fit: Жрец"))
    }

    @Test
    fun negative_requirements_affix_raises_score() {
        val base = stats("Защита: 18, Сопротивление: 166")
        val reduced = stats("Защита: 18, Сопротивление: 166, -16% Требования [10-20]")
        assertEquals(-16.0, reduced.single { it.key == "requirementsReduction" }.value!!, 0.0)

        val profiles = AdviceProfiles.ALL.filter { it.statWeight("requirementsReduction") > 0 }
        assertTrue(profiles.isNotEmpty())
        for (profile in profiles) {
            val gain = StatBlend.points(reduced, profile) - StatBlend.points(base, profile)
            assertTrue("${profile.id}: $gain", gain > 0)
        }
        // 16 × 3 / 12 = 4.
        val priestProfile = AdviceProfiles.PRIEST_PVE
        assertEquals(4, StatBlend.points(reduced, priestProfile) - StatBlend.points(base, priestProfile))

        val positive = listOf(ParsedStat("requirementsReduction", "Требования", value = 16.0, kind = StatKind.AFFIX))
        val negative = listOf(positive.single().copy(value = -16.0))
        assertEquals(StatBlend.points(positive, priestProfile), StatBlend.points(negative, priestProfile))
    }

    @Test
    fun losing_requirements_affix_lowers_gain() {
        val advice = advise(priest)
        assertTrue(advice.why, advice.why.contains("Требования -16 → 0"))
        assertTrue(advice.why, advice.why.contains("Вклад профиля +27."))
    }

    private fun gain(card: CharacterCard): Int {
        val gear = GearAdvisor()
        val profile = AdviceProfiles.resolve(card, emptyMap())
        return gear.reviewScores(boots, card.equipped.single(), profile).delta +
            gear.reviewRoleBonus(boots, card, Slot.BOOTS, profile)
    }

    private fun advise(vararg cards: CharacterCard): Advice = AdviceService().evaluateNewItem(
        boots,
        AdviceContext(characters = cards.toList(), stash = stash, selectedCharacter = "Маг"),
    ).first()

    private fun card(
        name: String,
        role: String,
        level: Int,
        strength: Int,
        intellect: Int,
        worn: EquippedItem,
    ) = CharacterCard(
        name = name,
        notePath = "Ligmar Online/Персонажи/$name.md",
        role = role,
        level = level,
        stats = heroStats(strength, intellect),
        equipped = listOf(worn),
    )

    private fun heroStats(strength: Int, intellect: Int) =
        Stats(listOf(StatLine("Сила", base = strength), StatLine("Интеллект", base = intellect)))

    private fun worn(power: Int, affixes: String) = EquippedItem(
        slot = Slot.BOOTS,
        name = "Волшебные башмаки",
        quality = ItemQuality.EPIC,
        rank = ItemRank.III,
        power = power,
        stats = stats("Защита: 18, Сопротивление: 166, $affixes"),
    )

    private fun stats(cell: String) = ItemNoteParser.parseStatCell(cell).stats
}
