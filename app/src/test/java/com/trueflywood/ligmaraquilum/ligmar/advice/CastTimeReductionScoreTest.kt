package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.inventory.ReviewScope
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.vision.FixtureImages
import com.trueflywood.ligmaraquilum.ligmar.vision.ItemCardTextParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Снижение времени активации с минусом усиливает вещь во всех советах. */
class CastTimeReductionScoreTest {
    private val archer = AdviceProfiles.ARCHER
    private val base = "Мощь: 80, Защита: 100, Сопротивление: 120"

    /** +20 Сопротивления дают около 13 очков: значимым улучшением вещь делает только -7%. */
    private val withResistance = "$base, +20 Сопротивление"
    private val upgraded = "$withResistance, -7% Время активации [7-7]"

    @Test
    fun negative_cast_time_affix_raises_score() {
        val plain = stats(base)
        val reduced = stats("$base, -7% Время активации [7-7]")
        val cast = reduced.single { it.key == "castTimeReduction" }
        assertEquals(-7.0, cast.value!!, 0.0)
        assertEquals(StatKind.AFFIX, cast.kind)

        val profiles = AdviceProfiles.ALL.filter { it.statWeight("castTimeReduction") > 0 }
        assertTrue(profiles.isNotEmpty())
        for (profile in profiles) {
            val gain = StatBlend.points(reduced, profile) - StatBlend.points(plain, profile)
            assertTrue("${profile.id}: $gain", gain > 0)
        }
        // 7 × 11 / 12 ≈ 6.
        assertEquals(6, StatBlend.points(reduced, archer) - StatBlend.points(plain, archer))

        val positive = ParsedStat("castTimeReduction", "Снижение времени активации", value = 7.0, kind = StatKind.AFFIX)
        assertEquals(StatBlend.points(listOf(positive), archer), StatBlend.points(listOf(cast), archer))
        val unknownKey = cast.copy(key = "unknown")
        assertEquals(StatBlend.points(listOf(cast), archer), StatBlend.points(listOf(unknownKey), archer))
    }

    @Test
    fun screenshot_advice_counts_cast_time_reduction_as_gain() {
        val item = screenshot("-7% Время активации [7]")
        val plain = screenshot(null)
        val context = AdviceContext(listOf(card(base)))
        val worn = context.characters.single().equipped.single()
        val gear = GearAdvisor()
        assertEquals(0, gear.reviewScores(plain, worn, archer).delta)
        assertEquals(6, gear.reviewScores(item, worn, archer).delta)

        val advice = AdviceService().evaluateNewItem(item, context).first()
        assertEquals(advice.why, Verdict.KEEP, advice.verdict)
        assertTrue(advice.why, advice.why.contains("Время активации 0 → -7"))
        assertTrue(advice.why, advice.why.contains("Вклад профиля +6."))
    }

    @Test
    fun real_card_keeps_sign_and_gains_score() {
        val item = ItemCardTextParser().parse(
            FixtureImages.loadText("screenshots/items/легкие-наручи/легендарный-viii-plus6/ocr.txt"),
        )
        val without = item.stats.filter { it.key != "castTimeReduction" }
        val gain = StatBlend.points(item.stats, archer) - StatBlend.points(without, archer)
        // 6,4 очка до округления суммы.
        assertTrue("$gain", gain in 6..7)
        val why = StatBlend.formatCompare(item.stats, without, archer, "Легкие наручи")
        assertTrue(why, why.contains("Время активации 0 → -7"))
    }

    @Test
    fun advice_after_stats_change_counts_cast_time_reduction_as_gain() {
        val advisor = StatsChangeAdvisor()
        val before = StatsBefore(20, mapOf("Ловкость" to 50))
        val control = advisor.nextStep("Лучник", before, AdviceContext(listOf(card(base, withResistance))))!!
        assertFalse(control.format(), control.advice.any { it.verdict == Verdict.EQUIP })

        val review = advisor.nextStep("Лучник", before, AdviceContext(listOf(card(base, upgraded))))!!
        assertUpgrade(review)
    }

    @Test
    fun advice_after_move_counts_cast_time_reduction_as_gain() {
        val advisor = StatsChangeAdvisor()
        val scope = ReviewScope(setOf(Slot.GLOVES), emptyMap())
        val control = advisor.nextStepAfterMove(scope, AdviceContext(listOf(card(base, withResistance))))
        assertFalse(control.format(), control.advice.any { it.verdict == Verdict.EQUIP })

        assertUpgrade(advisor.nextStepAfterMove(scope, AdviceContext(listOf(card(base, upgraded)))))
    }

    private fun assertUpgrade(review: StatsReview) {
        val advice = review.advice.single()
        assertEquals(review.format(), Verdict.EQUIP, advice.verdict)
        assertTrue(advice.why, advice.why.contains("Время активации 0 → -7"))
        assertTrue(advice.why, advice.why.contains("Вклад профиля +19."))
    }

    private fun screenshot(affix: String?): ParsedItem = ItemCardTextParser().parse(
        listOfNotNull(
            "Предмет", "Лёгкие наручи", "80 Мощь предмета", "Руки", "III уровень — Эпический",
            "100 Защита", "120 Сопротивление", affix,
            "Требования", "Мир: I", "Уровень: 15", "Ловкость: 20",
        ).joinToString("\n"),
    )

    private fun card(worn: String, pack: String? = null): CharacterCard {
        val md = buildString {
            appendLine("# Текущее состояние")
            appendLine("## Уровень: 20")
            appendLine("## Характеристики")
            appendLine("| **Характеристика** | **Значение** | **Бонус от снаряжения** |")
            appendLine("| --- | --- | --- |")
            appendLine("| Сила | 30 | 0 |")
            appendLine("| Ловкость | 60 | 0 |")
            appendLine("| Живучесть | 20 | 0 |")
            appendLine("| Интеллект | 5 | 0 |")
            appendLine("### Надетое")
            appendLine("| Слот | Предмет | Качество | Параметры |")
            appendLine("| --- | --- | --- | --- |")
            appendLine("| [[Руки]] | [[Лёгкие наручи]] | Эпический III | $worn |")
            appendLine("## Рюкзак")
            appendLine("| Предмет | Качество | Параметры | Требования |")
            appendLine("| --- | --- | --- | --- |")
            if (pack != null) appendLine("| [[Лёгкие наручи]] | Эпический III | $pack | Мир: I, Уровень: 15, Ловкость: 20 |")
        }
        return CharacterCardParser.parse(md, "Ligmar Online/Персонажи/Лучник.md", "Лучник")
    }

    private fun stats(cell: String) = ItemNoteParser.parseStatCell(cell).stats
}
