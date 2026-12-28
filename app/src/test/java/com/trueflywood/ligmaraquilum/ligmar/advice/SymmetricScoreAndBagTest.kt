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
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SymmetricScoreAndBagTest {
    private val advisor = AdviceService()

    private fun stat(key: String, label: String, value: Double, kind: StatKind = StatKind.AFFIX) =
        ParsedStat(key, label, value = value, kind = kind)

    private fun card(cls: String, vararg equipped: EquippedItem) = CharacterCard(
        name = cls,
        notePath = "Ligmar Online/Персонажи/$cls.md",
        role = cls,
        level = 40,
        stats = Stats(listOf(StatLine("Сила", total = 90))),
        equipped = equipped.toList(),
    )

    private fun advise(item: ParsedItem, card: CharacterCard, profile: AdviceProfileId? = null): Advice {
        val profiles = if (profile == null) emptyMap() else mapOf(card.name to ProfileSelection(profileId = profile))
        return advisor.evaluateNewItem(
            item,
            AdviceContext(characters = listOf(card), stash = Stash(notePath = ""), profileByClass = profiles),
        ).first()
    }

    @Test
    fun peers_count_power_and_enchant_like_candidate() {
        val candidate = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.V,
            power = 1551,
            enchant = 3,
        )
        val expected = ItemScore.of(candidate)
        assertEquals(
            expected,
            ItemScore.of(EquippedItem(Slot.AMULET, "Подвеска защиты", ItemQuality.EPIC, ItemRank.V, power = 1551, enchant = 3)),
        )
        assertEquals(
            expected,
            ItemScore.of(BackpackItem("Подвеска защиты", ItemQuality.EPIC, ItemRank.V, power = 1551, enchant = 3)),
        )
        assertEquals(
            expected,
            ItemScore.of(StashItem("Подвеска защиты", ItemQuality.EPIC, ItemRank.V, power = 1551, enchant = 3)),
        )
    }

    @Test
    fun tables_give_power_and_enchant_to_peers() {
        val params = "Заточка: +3, Мощь: 1551, Защита: 88, +37 Сопротивление [22-61]"
        val md = """
            # Текущее состояние
            Уровень: 40
            ## Надетое
            | Слот | Предмет | Качество | Параметры |
            | --- | --- | --- | --- |
            | Шея | [[Подвеска защиты]] | Эпический V | $params |
            ## Рюкзак
            | Предмет | Качество | Кол-во | Параметры |
            | --- | --- | ---: | --- |
            | [[Подвеска защиты]] | Эпический V | 1 | $params |
        """.trimIndent()
        val parsed = CharacterCardParser.parse(md, "x.md", "Убийца")
        assertEquals(1551, parsed.equipped.single().power)
        assertEquals(3, parsed.equipped.single().enchant)
        assertEquals(1551, parsed.backpack.single().power)
        assertEquals(3, parsed.backpack.single().enchant)

        val stash = StashParser.parse(
            """
            # Тайник
            | Предмет | Качество | Кол-во | Слот | Параметры |
            | --- | --- | ---: | --- | --- |
            | [[Подвеска защиты]] | Эпический V | 1 | Шея | $params |
            """.trimIndent(),
            "Ligmar Online/Тайник.md",
        ).items.single()
        assertEquals(1551, stash.power)
        assertEquals(3, stash.enchant)
    }

    @Test
    fun assassin_keeps_equipped_epic_v_pendant_by_stats() {
        val base = listOf(
            stat("defense", "Защита", 88.0, StatKind.BASE),
            stat("defense", "Защита", 54.0, StatKind.ENCHANT),
        )
        val upper = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.V,
            power = 1551,
            enchant = 3,
            stats = base + listOf(
                stat("health", "Здоровье", 49.0),
                stat("resistance", "Сопротивление", 30.0),
                stat("vitality", "Живучесть", 1.0),
            ),
            requirements = ParsedRequirements(world = ItemRank.II),
        )
        val lower = EquippedItem(
            slot = Slot.AMULET,
            name = "Подвеска защиты",
            quality = ItemQuality.EPIC,
            rank = ItemRank.V,
            power = 1551,
            enchant = 3,
            stats = base + listOf(
                stat("agility", "Ловкость", 1.0),
                stat("attackPause", "Пауза между атаками", -0.017),
                stat("resistance", "Сопротивление", 37.0),
            ),
        )
        val top = advise(upper, card("Убийца", lower))
        assertTrue(
            "верхняя подвеска не должна быть улучшением для Убийцы, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.SELL || top.verdict == Verdict.DISASSEMBLE,
        )
    }

    @Test
    fun mage_pve_keeps_equipped_hood_with_mana_and_defense() {
        val sockets = GemSockets.of(2, 2)
        val base = stat("mana", "Мана", 78.0, StatKind.BASE)
        val upper = ParsedItem(
            name = "Волшебный капюшон",
            slot = Slot.HELMET,
            slotLabel = "Голова",
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            power = 196,
            gemSockets = sockets,
            stats = listOf(
                base,
                stat("evasion", "Уклонение", 14.0),
                stat("resistance", "Сопротивление", 85.0),
                stat("stealth", "Скрытность", 1.0),
            ),
        )
        val lower = EquippedItem(
            slot = Slot.HELMET,
            name = "Волшебный капюшон",
            quality = ItemQuality.EPIC,
            rank = ItemRank.IV,
            sockets = sockets,
            power = 201,
            stats = listOf(
                base,
                stat("defense", "Защита", 33.0),
                stat("mana", "Мана", 47.0),
                stat("resistance", "Сопротивление", 68.0),
            ),
        )
        val scores = StatBlend.scores(
            ItemScore.of(upper), upper.stats, ItemScore.of(lower), lower.stats, AdviceProfiles.MAGE_PVE,
        )
        assertTrue(
            "нижний капюшон должен быть выше верхнего, got ${scores.candidate} / ${scores.peer}",
            scores.peer > scores.candidate,
        )
        val top = advise(upper, card("Маг", lower), AdviceProfileId.MAGE_PVE)
        assertTrue(
            "верхний капюшон не должен быть улучшением для Мага PvE, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.SELL || top.verdict == Verdict.DISASSEMBLE,
        )
    }

    private val bag = ParsedItem(
        name = "Волшебная сумка",
        slot = Slot.BELT,
        slotLabel = "Пояс",
        quality = ItemQuality.COMMON,
        tier = ItemRank.III,
        power = 27,
        stats = listOf(stat("resistance", "Сопротивление", 38.0, StatKind.BASE)),
        requirements = ParsedRequirements(world = ItemRank.I, level = 18),
    )

    private val lightBelt = EquippedItem(
        slot = Slot.BELT,
        name = "Легкий пояс",
        quality = ItemQuality.COMMON,
        rank = ItemRank.III,
        power = 27,
        stats = listOf(stat("evasion", "Уклонение", 25.0, StatKind.BASE)),
    )

    private fun assertTakesBag(top: Advice, who: String) {
        assertTrue(
            "$who должен взять сумку, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.KEEP || top.verdict == Verdict.GIVE || top.verdict == Verdict.EQUIP,
        )
        assertEquals(who, top.whomOrWhere)
    }

    @Test
    fun priest_archer_and_mage_take_bag_over_light_belt() {
        for (cls in listOf("Жрец", "Лучник", "Маг")) {
            assertTakesBag(advise(bag, card(cls, lightBelt)), cls)
        }
        assertTakesBag(advise(bag, card("Лучник")), "Лучник")
    }

    @Test
    fun assassin_bag_depends_on_build() {
        val assassin = card("Убийца", lightBelt)
        assertTakesBag(advise(bag, assassin, AdviceProfileId.ASSASSIN_ACTIVATION), "Убийца")
        assertTakesBag(advise(bag, card("Убийца"), AdviceProfileId.ASSASSIN_ACTIVATION), "Убийца")
        assertEquals(Verdict.SELL, advise(bag, assassin, AdviceProfileId.ASSASSIN_PAUSE).verdict)
    }

    @Test
    fun bag_exception_keeps_other_set_filters() {
        assertEquals(Verdict.SELL, advise(bag, card("Воин", lightBelt)).verdict)
        val heavyBelt = lightBelt.copy(name = "Тяжёлый пояс")
        assertEquals(Verdict.SELL, advise(bag, card("Лучник", heavyBelt)).verdict)
        val hood = bag.copy(name = "Волшебный капюшон", slot = Slot.HELMET, slotLabel = "Голова")
        assertEquals(Verdict.SELL, advise(hood, card("Лучник")).verdict)
    }
}
