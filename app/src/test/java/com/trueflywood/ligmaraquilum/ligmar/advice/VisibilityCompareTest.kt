package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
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
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Правило владельца 2026-12-20: Заметность проигрывает сравнимой вещи без неё.
 * Пара: advice-pairs/podveska-zaschity-redkiy-iii-strazh.
 */
class VisibilityCompareTest {
    private val advisor = AdviceService()

    @Test
    fun recorded_pair_upper_with_visibility_loses_for_guardian() {
        val pair = loadRecordedPair()
        val upper = pairItem(pair, "upper")
        val lower = pairEquipped(pair, "lower")
        val outcome = advisor.evaluateNewItemOutcome(
            upper,
            AdviceContext(characters = listOf(guardian(lower)), stash = Stash(notePath = "")),
        )
        val top = outcome.advice.first()
        assertTrue(
            "upper +5 Заметность must lose to lower for Страж, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.SELL || top.verdict == Verdict.DISASSEMBLE,
        )
        assertTrue(
            "why should mention Заметность, got: ${top.why}",
            top.why.contains("Заметность"),
        )
        assertNull(
            "hint must hide when only one side has Заметность, got: ${outcome.comparisonHint}",
            outcome.comparisonHint,
        )
    }

    @Test
    fun recorded_pair_lower_without_visibility_wins_for_guardian() {
        val pair = loadRecordedPair()
        val lower = pairItem(pair, "lower")
        val upper = pairEquipped(pair, "upper")
        val outcome = advisor.evaluateNewItemOutcome(
            lower,
            AdviceContext(characters = listOf(guardian(upper)), stash = Stash(notePath = "")),
        )
        val top = outcome.advice.first()
        assertTrue(
            "lower without Заметность must win for Страж, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.GIVE ||
                top.verdict == Verdict.EQUIP ||
                top.verdict == Verdict.KEEP,
        )
        assertEquals("Страж", top.whomOrWhere)
        assertNull(
            "hint must hide when only one side has Заметность, got: ${outcome.comparisonHint}",
            outcome.comparisonHint,
        )
    }

    @Test
    fun recorded_pair_upper_loses_even_when_health_would_keep_for_mage_pve() {
        val pair = loadRecordedPair()
        val upper = pairItem(pair, "upper")
        val lower = pairEquipped(pair, "lower")
        val mage = CharacterCard(
            name = "Маг",
            notePath = "Ligmar Online/Персонажи/Маг.md",
            role = "Маг",
            level = 40,
            stats = Stats(listOf(StatLine("Интеллект", total = 90))),
            equipped = listOf(lower),
        )
        val advice = advisor.evaluateNewItem(
            upper,
            AdviceContext(
                characters = listOf(mage),
                stash = Stash(notePath = ""),
                profileByClass = mapOf(
                    "Маг" to ProfileSelection(profileId = AdviceProfileId.MAGE_PVE),
                ),
            ),
        )
        val top = advice.first()
        assertTrue(
            "upper with Заметность must lose for Маг PvE too, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.SELL || top.verdict == Verdict.DISASSEMBLE,
        )
    }

    @Test
    fun both_or_neither_visibility_keeps_stat_blend() {
        val profile = AdviceProfiles.GUARDIAN
        val withVis = listOf(
            ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
            ParsedStat("visibility", "Заметность", value = 5.0, kind = StatKind.AFFIX),
        )
        val alsoVis = listOf(
            ParsedStat("defense", "Защита", value = 20.0, kind = StatKind.BASE),
            ParsedStat("visibility", "Заметность", value = 2.0, kind = StatKind.AFFIX),
        )
        val noVis = listOf(
            ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
            ParsedStat("health", "Здоровье", value = 10.0, kind = StatKind.AFFIX),
        )
        val both = StatBlend.scores(300, withVis, 300, alsoVis, profile)
        val adjustedBoth = VisibilityCompare.adjust(both, withVis, alsoVis, comparable = true)
        assertEquals(both.candidate, adjustedBoth.candidate)
        assertEquals(both.peer, adjustedBoth.peer)

        val neitherLeft = listOf(
            ParsedStat("defense", "Защита", value = 40.0, kind = StatKind.BASE),
        )
        val neither = StatBlend.scores(300, neitherLeft, 300, noVis, profile)
        val adjustedNeither = VisibilityCompare.adjust(neither, neitherLeft, noVis, comparable = true)
        assertEquals(neither.candidate, adjustedNeither.candidate)
        assertEquals(neither.peer, adjustedNeither.peer)
    }

    @Test
    fun different_rarity_does_not_apply_visibility_rule() {
        val candidate = listOf(
            ParsedStat("visibility", "Заметность", value = 5.0, kind = StatKind.AFFIX),
        )
        val peer = listOf(
            ParsedStat("defense", "Защита", value = 10.0, kind = StatKind.BASE),
        )
        val scores = StatBlend.Scores(candidate = 400, peer = 300, blended = true)
        val adjusted = VisibilityCompare.adjust(scores, candidate, peer, comparable = false)
        assertEquals(400, adjusted.candidate)
        assertFalse(
            VisibilityCompare.isComparable(
                candidateSlot = Slot.AMULET,
                candidateName = "Подвеска защиты",
                candidateKind = null,
                candidateRank = ItemRank.III,
                candidateQuality = ItemQuality.EPIC,
                peerSlot = Slot.AMULET,
                peerName = "Подвеска защиты",
                peerItemType = "подвеска",
                peerRank = ItemRank.III,
                peerQuality = ItemQuality.RARE,
            ),
        )
    }

    @Test
    fun hint_hides_when_only_candidate_has_visibility() {
        val item = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.RARE,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
                ParsedStat("visibility", "Заметность", value = 5.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(level = 15),
        )
        val card = CharacterCard(
            name = "Страж",
            notePath = "Ligmar Online/Персонажи/Страж.md",
            role = "Страж",
            level = 40,
            equipped = listOf(
                EquippedItem(
                    slot = Slot.AMULET,
                    name = "Подвеска защиты",
                    quality = ItemQuality.RARE,
                    rank = ItemRank.III,
                    stats = listOf(
                        ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
                    ),
                ),
            ),
        )
        val hint = WeightComparisonHint.build(
            item = item,
            slot = Slot.AMULET,
            context = AdviceContext(characters = listOf(card), stash = Stash(notePath = "")),
            preferredCharacter = "Страж",
        )
        assertNull(hint)
    }

    @Test
    fun hint_shows_when_neither_has_visibility() {
        val item = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.RARE,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(level = 15),
        )
        val card = CharacterCard(
            name = "Страж",
            notePath = "Ligmar Online/Персонажи/Страж.md",
            role = "Страж",
            level = 40,
            equipped = listOf(
                EquippedItem(
                    slot = Slot.AMULET,
                    name = "Подвеска защиты",
                    quality = ItemQuality.RARE,
                    rank = ItemRank.III,
                    stats = listOf(
                        ParsedStat("defense", "Защита", value = 30.0, kind = StatKind.BASE),
                    ),
                ),
            ),
        )
        val hint = WeightComparisonHint.build(
            item = item,
            slot = Slot.AMULET,
            context = AdviceContext(characters = listOf(card), stash = Stash(notePath = "")),
            preferredCharacter = "Страж",
        )
        assertTrue(hint != null && hint.contains("Подвеска защиты"))
    }

    private fun guardian(equipped: EquippedItem): CharacterCard = CharacterCard(
        name = "Страж",
        notePath = "Ligmar Online/Персонажи/Страж.md",
        role = "Страж",
        level = 40,
        stats = Stats(listOf(StatLine("Живучесть", total = 80))),
        equipped = listOf(equipped),
    )

    private fun pairItem(pair: JSONObject, side: String): ParsedItem {
        val card = pair.getJSONObject("items").getJSONObject(side)
        return ParsedItem(
            name = card.getString("name"),
            slot = Slot.AMULET,
            quality = ItemQuality.RARE,
            tier = ItemRank.III,
            power = card.getInt("power"),
            stats = pairStats(card.getJSONObject("stats")),
            requirements = ParsedRequirements(
                world = ItemRank.I,
                level = card.getJSONObject("requirements").getInt("level"),
            ),
        )
    }

    private fun pairEquipped(pair: JSONObject, side: String): EquippedItem {
        val card = pair.getJSONObject("items").getJSONObject(side)
        return EquippedItem(
            slot = Slot.AMULET,
            name = card.getString("name"),
            quality = ItemQuality.RARE,
            rank = ItemRank.III,
            power = card.getInt("power"),
            stats = pairStats(card.getJSONObject("stats")),
        )
    }

    private fun pairStats(stats: JSONObject): List<ParsedStat> {
        val out = ArrayList<ParsedStat>()
        val keys = stats.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val obj = stats.getJSONObject(rawKey)
            val kind = StatKind.valueOf(obj.getString("kind"))
            val key = when {
                rawKey.startsWith("defense") -> "defense"
                else -> rawKey
            }
            val label = obj.optString("label").ifBlank {
                when (key) {
                    "defense" -> "Защита"
                    "health" -> "Здоровье"
                    "visibility" -> "Заметность"
                    "resistance" -> "Сопротивление"
                    else -> key
                }
            }
            out += ParsedStat(
                key = key,
                label = label,
                value = obj.getDouble("value"),
                kind = kind,
            )
        }
        return out
    }

    private fun loadRecordedPair(): JSONObject {
        val relative = "advice-pairs/podveska-zaschity-redkiy-iii-strazh/pair.json"
        val candidates = listOf(
            File(relative),
            File("..", relative),
            File("../..", relative),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("recorded pair missing: $relative (cwd=${File(".").canonicalPath})")
        return JSONObject(file.readText(Charsets.UTF_8))
    }
}
