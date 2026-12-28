package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import com.trueflywood.ligmaraquilum.ligmar.vision.FixtureImages
import com.trueflywood.ligmaraquilum.ligmar.vision.ItemCardTextParser
import org.junit.Assert.assertEquals
import org.junit.Test

/** Карточки Воина и Стража в формате базы и броня из лога v0.1.81. */
class CharacterCardAdviceTest {
    private val warrior = card("fixtures/ligmar/warrior-fists.md", "Воин")
    private val guardian = card("fixtures/ligmar/guardian.md", "Страж")

    @Test
    fun stats_use_value_column_plus_gear_bonus() {
        assertEquals(24, warrior.level)
        assertEquals(74, warrior.stats.totalOrBase("Сила"))
        assertEquals(48, warrior.stats.totalOrBase("Ловкость"))
        assertEquals(16, guardian.level)
        assertEquals(20, guardian.stats.totalOrBase("Сила"))
        assertEquals(20, guardian.stats.totalOrBase("Ловкость"))
    }

    @Test
    fun guardian_role_ignores_backpack_item_requirements() {
        assertEquals("Страж", guardian.role)
        assertEquals("Воин", warrior.role)
        assertEquals(AdviceProfileId.GUARDIAN, AdviceProfiles.resolve(guardian, emptyMap()).id)

        val noRoleSection = CharacterCardParser.parse(
            """
            # Текущее состояние
            Уровень: 16
            ## Рюкзак
            | Предмет | Качество | Требования |
            | --- | --- | --- |
            | [[Топор]] | Обычный III | Мир: I, Класс: Воин, Страж, Уровень: 14 |
            """.trimIndent(),
            "Ligmar Online/Персонажи/Страж.md",
        )
        assertEquals(null, noRoleSection.role)
        assertEquals("Страж", LigmarClassMatcher.characterClass(noRoleSection))
    }

    @Test
    fun sockets_and_req_level_come_from_params_and_requirements() {
        val armor = warrior.equipped.single { it.slot == Slot.ARMOR }
        assertEquals(1, armor.sockets.empty)
        assertEquals(2, warrior.equipped.single { it.slot == Slot.GLOVES }.sockets.empty)
        assertEquals(0, warrior.equipped.single { it.slot == Slot.WEAPON }.sockets.total)

        val packed = guardian.backpack.single { it.name == "Тяжёлая броня" }
        assertEquals(1, packed.sockets.empty)
        assertEquals(13, packed.reqLevel)
        assertEquals(ItemRank.III, packed.rank)
        assertEquals(14, guardian.backpack.single { it.name == "Топор" }.reqLevel)
        assertEquals(3, warrior.backpack.single { it.name == "Тяжёлые рукавицы" }.sockets.empty)
    }

    @Test
    fun heavy_armor_is_given_to_warrior() {
        val item = ItemCardTextParser().parse(
            FixtureImages.loadText("screenshots/items/тяжелая-броня/эпический-iv-a2/ocr.txt"),
        ).copy(name = "Тяжёлая броня")
        assertEquals(54, item.requirements.strength)

        val stash = StashParser.parse(
            """
            ## Содержимое
            | Предмет | Качество | Уровень | Слот | Параметры |
            | --- | --- | --- | --- | --- |
            | [[Тяжёлая броня]] | Эпический | IV | Грудь | Защита: 325, Сопротивление: 136, +62 Защита [22-69], +3 Заметность [2-8] |
            | [[Лёгкая броня]] | Редкий | III | Грудь | Защита: 74, Сопротивление: 114, -18% Требования [10-20] |
            """.trimIndent(),
            "Ligmar Online/Тайник.md",
        )
        val advice = advise(item, listOf(warrior, archer(), guardian), stash)
        assertEquals(advice.why, Verdict.GIVE, advice.verdict)
        assertEquals("Воин", advice.whomOrWhere)
    }

    private fun advise(
        item: ParsedItem,
        cards: List<CharacterCard>,
        stash: Stash,
    ): Advice = AdviceService().evaluateNewItem(
        item,
        AdviceContext(characters = cards, stash = stash, selectedCharacter = "Маг"),
    ).first()

    private fun archer() = CharacterCard(
        name = "Лучник",
        notePath = "Ligmar Online/Персонажи/Лучник.md",
        level = 20,
        equipped = listOf(
            EquippedItem(
                slot = Slot.ARMOR,
                name = "Лёгкая броня",
                quality = ItemQuality.EPIC,
                rank = ItemRank.III,
                power = 85,
                stats = stats("Защита: 81, Сопротивление: 124, +37 Мана [8-40], +32 Сопротивление [14-45], +1 Скрытность [1-2]"),
            ),
        ),
        backpack = listOf(
            BackpackItem(
                name = "Лёгкая броня",
                quality = ItemQuality.EPIC,
                rank = ItemRank.IV,
                slotHint = Slot.ARMOR,
                itemType = "броня",
                stats = stats("Защита: 139, Сопротивление: 214, +14 Здоровье [5-20], -1% Получаемый физ. урон [1-1], +1 Скрытность [1-2]"),
            ),
        ),
    )

    private fun stats(cell: String): List<ParsedStat> = ItemNoteParser.parseStatCell(cell).stats

    private fun card(path: String, name: String): CharacterCard = CharacterCardParser.parse(
        FixtureImages.loadText(path),
        "Ligmar Online/Персонажи/$name.md",
        name,
    )
}
