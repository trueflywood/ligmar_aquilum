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
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Правило владельца 2026-12-28: Заметность и Скрытность почти бесполезны, вес 0.
 * Жёсткого запрета нет; пары решают веса профилей.
 * Пары: advice-pairs/podveska-zaschity-redkiy-iii-strazh и tyazhelaya-bronya-epicheskiy-iv-voin.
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
        assertTrue(
            "hint should show when only one side has Заметность, got: ${outcome.comparisonHint}",
            outcome.comparisonHint?.contains("Подвеска защиты") == true,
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
        assertTrue(
            "hint should show when only one side has Заметность, got: ${outcome.comparisonHint}",
            outcome.comparisonHint?.contains("Подвеска защиты") == true,
        )
    }

    @Test
    fun recorded_pair_upper_loses_for_mage_pve_by_weights() {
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
    fun recorded_pair_upper_loses_for_priest_pve_by_weights() {
        val pair = loadRecordedPair()
        val upper = pairItem(pair, "upper")
        val lower = pairEquipped(pair, "lower")
        val priest = CharacterCard(
            name = "Жрец",
            notePath = "Ligmar Online/Персонажи/Жрец.md",
            role = "Жрец",
            level = 40,
            stats = Stats(listOf(StatLine("Интеллект", total = 90))),
            equipped = listOf(lower),
        )
        val top = advisor.evaluateNewItem(
            upper,
            AdviceContext(
                characters = listOf(priest),
                stash = Stash(notePath = ""),
                profileByClass = mapOf(
                    "Жрец" to ProfileSelection(profileId = AdviceProfileId.PRIEST_PVE),
                ),
            ),
        ).first()
        assertTrue(
            "upper with Заметность must lose for Жрец PvE too, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.SELL || top.verdict == Verdict.DISASSEMBLE,
        )
    }

    @Test
    fun recorded_armor_with_visibility_and_more_sockets_wins_for_every_warrior() {
        val pair = loadRecordedPair("tyazhelaya-bronya-epicheskiy-iv-voin")
        val items = pair.getJSONObject("items")
        val upperCard = items.getJSONObject("upper")
        val lowerCard = items.getJSONObject("lower")
        val upperSockets = upperCard.getInt("emptySockets")
        val lowerSockets = lowerCard.getInt("emptySockets")
        val upper = ParsedItem(
            name = upperCard.getString("name"),
            slot = Slot.ARMOR,
            slotLabel = upperCard.getString("slot"),
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            power = upperCard.getInt("power"),
            gemSockets = GemSockets.of(upperSockets, upperSockets),
            stats = pairStats(upperCard.getJSONObject("stats")),
        )
        val lower = EquippedItem(
            slot = Slot.ARMOR,
            name = lowerCard.getString("name"),
            quality = ItemQuality.EPIC,
            rank = ItemRank.IV,
            power = lowerCard.getInt("power"),
            sockets = GemSockets.of(lowerSockets, lowerSockets),
            stats = pairStats(lowerCard.getJSONObject("stats")),
        )
        val warrior = CharacterCard(
            name = "Воин",
            notePath = "Ligmar Online/Персонажи/Воин.md",
            role = "Воин",
            level = 40,
            stats = Stats(listOf(StatLine("Сила", total = 80))),
            equipped = listOf(lower),
        )
        for (profile in AdviceProfiles.forClass("Воин")) {
            val top = advisor.evaluateNewItem(
                upper,
                AdviceContext(
                    characters = listOf(warrior),
                    stash = Stash(notePath = ""),
                    profileByClass = mapOf("Воин" to ProfileSelection(profileId = profile.id)),
                ),
            ).first()
            assertTrue(
                "upper armor must win for ${profile.id}, got ${top.verdict}: ${top.why}",
                top.verdict == Verdict.GIVE || top.verdict == Verdict.EQUIP || top.verdict == Verdict.KEEP,
            )
            assertEquals("Воин", top.whomOrWhere)
        }
    }

    @Test
    fun visibility_and_stealth_have_zero_weight_in_every_profile() {
        for (profile in AdviceProfiles.ALL) {
            assertEquals("${profile.id} visibility", 0, profile.statWeight("visibility"))
            assertEquals("${profile.id} stealth", 0, profile.statWeight("stealth"))
        }
    }

    @Test
    fun every_warrior_profile_values_defense_resistance_and_extras() {
        for (profile in AdviceProfiles.forClass("Воин")) {
            val defense = profile.statWeight("defense")
            val resistance = profile.statWeight("resistance")
            assertTrue("${profile.id} defense", defense > 0)
            assertEquals("${profile.id} defense and resistance", defense, resistance)
            for (key in listOf("strength", "agility", "critChance", "accuracy")) {
                assertTrue("${profile.id} $key", profile.statWeight(key) > 0)
            }
        }
    }

    @Test
    fun different_rarity_is_not_comparable() {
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
    fun hint_shows_when_only_candidate_has_visibility() {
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
        assertTrue(hint != null && hint.contains("Подвеска защиты"))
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

    private fun loadRecordedPair(id: String = "podveska-zaschity-redkiy-iii-strazh"): JSONObject {
        val relative = "advice-pairs/$id/pair.json"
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
