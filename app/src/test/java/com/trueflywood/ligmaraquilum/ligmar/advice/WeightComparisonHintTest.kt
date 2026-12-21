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
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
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
    fun identical_magic_bags_without_affixes_hide_hint() {
        val stats = listOf(
            ParsedStat("resistance", "Сопротивление", value = 38.0, kind = StatKind.BASE),
        )
        val item = ParsedItem(
            name = "Волшебная сумка",
            slot = Slot.BELT,
            quality = ItemQuality.COMMON,
            tier = ItemRank.III,
            power = 27,
            stats = stats,
            requirements = ParsedRequirements(world = ItemRank.I, level = 18),
        )
        val warrior = beltCard("Воин", "Волшебная сумка", stats)
        val archer = beltCard("Лучник", "Волшебная сумка", stats)
        val priest = beltCard(
            "Жрец",
            "Легкий пояс",
            listOf(ParsedStat("evasion", "Уклонение", value = 25.0, kind = StatKind.BASE)),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(characters = listOf(warrior, archer, priest), stash = Stash(notePath = "")),
        )
        assertNull(
            "одинаковые базы и нет аффиксов — подсказку не показывать, got: ${outcome.comparisonHint}",
            outcome.comparisonHint,
        )
        assertTrue(outcome.advice.isNotEmpty())
    }

    @Test
    fun differing_base_stats_still_show_hint_without_affixes() {
        val item = ParsedItem(
            name = "Волшебная сумка",
            slot = Slot.BELT,
            quality = ItemQuality.COMMON,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("resistance", "Сопротивление", value = 38.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(level = 18),
        )
        val card = beltCard(
            "Воин",
            "Волшебная сумка",
            listOf(ParsedStat("resistance", "Сопротивление", value = 30.0, kind = StatKind.BASE)),
        )
        val hint = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(characters = listOf(card), stash = Stash(notePath = "")),
        ).comparisonHint
        assertNotNull(hint)
        assertTrue(hint!!.contains("Волшебная сумка"))
        assertTrue(hint.contains("надето у Воин"))
    }

    @Test
    fun same_bases_and_matching_affixes_hide_hint() {
        val stats = listOf(
            ParsedStat("resistance", "Сопротивление", value = 25.0, kind = StatKind.BASE),
            ParsedStat("accuracy", "Меткость", value = 5.0, kind = StatKind.AFFIX),
        )
        val item = ParsedItem(
            name = "Волшебная сумка",
            slot = Slot.BELT,
            quality = ItemQuality.EPIC,
            tier = ItemRank.II,
            stats = stats,
            requirements = ParsedRequirements(level = 11),
        )
        val hint = WeightComparisonHint.build(
            item = item,
            slot = Slot.BELT,
            context = AdviceContext(
                characters = listOf(beltCard("Маг", "Волшебная сумка", stats, ItemQuality.EPIC, ItemRank.II)),
                stash = Stash(notePath = ""),
            ),
            preferredCharacter = "Маг",
        )
        assertNull(hint)
    }

    @Test
    fun copy_is_skipped_when_another_same_item_has_different_affixes() {
        val copy = listOf(
            ParsedStat("resistance", "Сопротивление", value = 38.0, kind = StatKind.BASE),
        )
        val different = listOf(
            ParsedStat("resistance", "Сопротивление", value = 38.0, kind = StatKind.BASE),
            ParsedStat("accuracy", "Меткость", value = 2.0, kind = StatKind.AFFIX),
        )
        val item = ParsedItem(
            name = "Волшебная сумка",
            slot = Slot.BELT,
            quality = ItemQuality.COMMON,
            tier = ItemRank.III,
            stats = copy,
            requirements = ParsedRequirements(level = 18),
        )
        val hint = WeightComparisonHint.build(
            item = item,
            slot = Slot.BELT,
            context = AdviceContext(
                characters = listOf(
                    beltCard("Воин", "Волшебная сумка", copy),
                    beltCard("Лучник", "Волшебная сумка", different),
                ),
                stash = Stash(notePath = ""),
            ),
            preferredCharacter = "Жрец",
        )
        assertNotNull(hint)
        assertTrue(hint!!.contains("надето у Лучник"))
        assertTrue(!hint.contains("надето у Воин"))
    }

    @Test
    fun unknown_peer_stats_are_not_treated_as_no_affixes() {
        val item = ParsedItem(
            name = "Волшебная сумка",
            slot = Slot.BELT,
            quality = ItemQuality.COMMON,
            tier = ItemRank.III,
            stats = listOf(
                ParsedStat("resistance", "Сопротивление", value = 38.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(level = 18),
        )
        val hint = WeightComparisonHint.build(
            item = item,
            slot = Slot.BELT,
            context = AdviceContext(
                characters = listOf(beltCard("Воин", "Волшебная сумка", emptyList())),
                stash = Stash(notePath = ""),
            ),
            preferredCharacter = "Воин",
        )
        assertNotNull(hint)
    }

    @Test
    fun different_rank_hides_hint() {
        val outcome = advisor.evaluateNewItemOutcome(
            epicHelmet(ItemRank.IV),
            AdviceContext(characters = listOf(warrior), stash = Stash(notePath = "")),
        )
        assertNull(outcome.comparisonHint)
    }

    private fun beltCard(
        name: String,
        itemName: String,
        stats: List<ParsedStat>,
        quality: ItemQuality = ItemQuality.COMMON,
        rank: ItemRank = ItemRank.III,
    ): CharacterCard = CharacterCard(
        name = name,
        notePath = "Ligmar Online/Персонажи/$name.md",
        role = name,
        level = 20,
        equipped = listOf(
            EquippedItem(
                slot = Slot.BELT,
                name = itemName,
                quality = quality,
                rank = rank,
                stats = stats,
            ),
        ),
    )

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
