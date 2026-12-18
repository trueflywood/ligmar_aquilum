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
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightComparisonHintTest {
    private val advisor = AdviceService()

    private val warrior: CharacterCard by lazy {
        CharacterCardParser.parse(
            markdown = readFixture("fixtures/ligmar/warrior.md"),
            notePath = "Ligmar Online/Персонажи/Воин.md",
            fallbackName = "Воин",
        )
    }

    private val stash: Stash by lazy {
        StashParser.parse(
            markdown = readFixture("fixtures/ligmar/stash.md"),
            notePath = "Ligmar Online/Тайник.md",
        )
    }

    @Test
    fun same_type_same_rank_same_quality_equipped_shows_hint_without_changing_verdict() {
        val item = epicHelmet(ItemRank.III)
        val ctx = AdviceContext(characters = listOf(warrior), stash = stash)
        val withoutPeerQualityGap = advisor.evaluateNewItemOutcome(item, ctx)
        val verdict = withoutPeerQualityGap.advice.first().verdict
        val hint = withoutPeerQualityGap.comparisonHint
        assertNotNull(hint)
        assertTrue(hint!!.contains("Шлем берсерка"))
        assertTrue(hint.contains("надето у Воин"))
        assertTrue(hint.contains("скрин сравнения"))
        // Тот же вердикт, что у советника без чтения подсказки.
        assertEquals(verdict, advisor.evaluateNewItem(item, ctx).first().verdict)
        assertTrue(withoutPeerQualityGap.advice.first().why.isNotBlank())
    }

    @Test
    fun clear_quality_gap_hides_hint() {
        // Надето Эпик III; кандидат Легенда IV — явный разрыв качества/уровня.
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 120,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(characters = listOf(warrior), stash = stash),
        )
        assertTrue(
            outcome.advice.first().verdict == Verdict.GIVE ||
                outcome.advice.first().verdict == Verdict.EQUIP,
        )
        assertNull(outcome.comparisonHint)
    }

    @Test
    fun same_rank_different_quality_hides_hint() {
        val item = ParsedItem(
            name = "Шлем стража",
            slot = Slot.HELMET,
            quality = ItemQuality.RARE,
            tier = ItemRank.III,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(characters = listOf(warrior), stash = Stash(notePath = "")),
        )
        assertNull(outcome.comparisonHint)
    }

    @Test
    fun different_item_type_hides_hint() {
        val card = CharacterCard(
            name = "Страж",
            notePath = "Ligmar Online/Персонажи/Страж.md",
            role = "Страж",
            level = 40,
            equipped = listOf(
                EquippedItem(Slot.AMULET, "Амулет стойкости", ItemQuality.EPIC, ItemRank.V),
            ),
        )
        val item = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.V,
            requirements = ParsedRequirements(level = 33),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(characters = listOf(card), stash = Stash(notePath = "")),
        )
        assertNull(outcome.comparisonHint)
    }

    @Test
    fun backpack_peer_names_location() {
        val card = warrior.copy(
            equipped = warrior.equipped.filter { it.slot != Slot.HELMET },
            backpack = listOf(
                BackpackItem(
                    name = "Шлем запаса",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.III,
                    slotHint = Slot.HELMET,
                    itemType = "шлем",
                ),
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            epicHelmet(ItemRank.III),
            AdviceContext(characters = listOf(card), stash = Stash(notePath = "")),
        )
        val hint = outcome.comparisonHint
        assertNotNull(hint)
        assertTrue(hint!!.contains("Шлем запаса"))
        assertTrue(hint.contains("в рюкзаке Воин"))
    }

    @Test
    fun stash_peer_names_location() {
        val card = warrior.copy(
            equipped = warrior.equipped.filter { it.slot != Slot.HELMET },
            backpack = emptyList(),
        )
        val stashWithPeer = Stash(
            notePath = "Ligmar Online/Тайник.md",
            items = listOf(
                StashItem(
                    name = "Шлем тайника",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.III,
                    slotHint = Slot.HELMET,
                    itemType = "шлем",
                ),
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            epicHelmet(ItemRank.III),
            AdviceContext(characters = listOf(card), stash = stashWithPeer),
        )
        val hint = outcome.comparisonHint
        assertNotNull(hint)
        assertTrue(hint!!.contains("Шлем тайника"))
        assertTrue(hint.contains("в тайнике"))
    }

    @Test
    fun different_rank_hides_hint() {
        val outcome = advisor.evaluateNewItemOutcome(
            epicHelmet(ItemRank.IV),
            AdviceContext(characters = listOf(warrior), stash = Stash(notePath = "")),
        )
        assertNull(outcome.comparisonHint)
    }

    private fun epicHelmet(rank: ItemRank): ParsedItem = ParsedItem(
        name = "Шлем ветра",
        slot = Slot.HELMET,
        quality = ItemQuality.EPIC,
        tier = rank,
        requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
    )

    private fun readFixture(path: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream(path)) {
            "fixture missing: $path"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
