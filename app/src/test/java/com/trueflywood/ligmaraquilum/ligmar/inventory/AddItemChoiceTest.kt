package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.persist.PersistJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AddItemChoiceTest {
    private val pendant = ParsedItem(
        name = "Подвеска защиты",
        slot = Slot.AMULET,
        slotLabel = "Шея",
        quality = ItemQuality.EPIC,
        tier = ItemRank.III,
        power = 200,
        requirements = ParsedRequirements(level = 20),
    )

    private fun worn(quality: ItemQuality, power: Int) =
        EquippedItem(Slot.AMULET, "Подвеска защиты", quality, ItemRank.III, power = power)

    private fun hero(name: String, item: EquippedItem?, level: Int = 25) = CharacterCard(
        name = name,
        notePath = "Ligmar Online/Персонажи/$name.md",
        level = level,
        equipped = listOfNotNull(item),
    )

    private val weak = worn(ItemQuality.COMMON, 40)
    private val close = worn(ItemQuality.EPIC, 100) // +5: небольшое улучшение
    private val strong = worn(ItemQuality.LEGENDARY, 400)

    private fun context(vararg cards: CharacterCard) =
        AdviceContext(characters = cards.toList(), selectedCharacter = "Воин")

    private fun advise(ctx: AdviceContext, item: ParsedItem = pendant) =
        AdviceService().evaluateNewItemOutcome(item, ctx)

    private fun snapshot(ctx: AdviceContext) = InventorySnapshot(
        ctx.characters.map { InventoryOwner(it.notePath, it.name, false) } +
            InventoryOwner("Ligmar Online/Тайник.md", "Тайник", true),
    )

    private fun choice(ctx: AdviceContext, outcome: AdviceOutcome? = advise(ctx)) =
        AddItemChoice(snapshot(ctx), outcome, "Воин")

    private fun AddItemChoice.pick(name: String) = selectRecipient(owners.indexOfFirst { it.name == name })

    @Test
    fun only_equip_and_backpack_are_offered() {
        assertEquals(listOf("Надеть", "В рюкзак"), AddItemChoice.PLACEMENTS.map { it.label })
    }

    @Test
    fun backpack_is_default_without_advice() {
        val c = choice(context(hero("Воин", null)), null)
        assertEquals("Воин", c.recipient.name)
        assertEquals(Placement.BACKPACK, c.placement)
    }

    @Test
    fun backpack_when_advice_says_sell() {
        val ctx = context(hero("Воин", strong))
        assertEquals(Verdict.SELL, advise(ctx).advice.first().verdict)
        assertEquals(Placement.BACKPACK, choice(ctx).placement)
    }

    @Test
    fun backpack_for_growth_even_with_empty_slot() {
        val ctx = context(hero("Воин", null, level = 19))
        val advice = advise(ctx).advice.first()
        assertEquals(Verdict.KEEP, advice.verdict)
        assertTrue(advice.why, advice.why.contains("на вырост"))
        assertEquals(Placement.BACKPACK, choice(ctx).placement)
    }

    @Test
    fun equip_when_advice_keeps_upgrade_for_current_hero() {
        for (current in listOf(null, weak)) {
            val ctx = context(hero("Воин", current), hero("Страж", strong))
            val outcome = advise(ctx)
            assertEquals(Verdict.KEEP, outcome.advice.first().verdict)
            assertEquals("Воин", outcome.advice.first().whomOrWhere)
            val c = choice(ctx, outcome)
            assertEquals("Воин", c.recipient.name)
            assertEquals(Placement.EQUIP, c.placement)
        }
    }

    @Test
    fun equip_for_explicit_equip_verdict() {
        val ctx = context(hero("Воин", null)).copy(selectedCharacter = null)
        val outcome = advise(ctx)
        assertEquals(Verdict.EQUIP, outcome.advice.first().verdict)
        assertEquals(Placement.EQUIP, choice(ctx, outcome).placement)
        assertEquals(Placement.EQUIP, choice(ctx, outcome.copy(equipFor = null)).placement)
    }

    @Test
    fun equip_when_given_item_is_to_be_worn() {
        for (theirs in listOf(null, weak)) {
            val ctx = context(hero("Воин", strong), hero("Страж", theirs))
            val outcome = advise(ctx)
            assertEquals(Verdict.GIVE, outcome.advice.first().verdict)
            assertEquals("Страж", outcome.advice.first().whomOrWhere)
            val c = choice(ctx, outcome)
            assertEquals("Страж", c.recipient.name)
            assertEquals(Placement.EQUIP, c.placement)
        }
    }

    @Test
    fun backpack_when_given_item_is_not_to_be_worn() {
        for (other in listOf(hero("Страж", close), hero("Страж", null, level = 19))) {
            val ctx = context(hero("Воин", strong), other)
            val outcome = advise(ctx)
            assertEquals(outcome.advice.first().why, Verdict.GIVE, outcome.advice.first().verdict)
            val c = choice(ctx, outcome)
            assertEquals("Страж", c.recipient.name)
            assertEquals(Placement.BACKPACK, c.placement)
        }
    }

    @Test
    fun changing_recipient_follows_advice_for_that_recipient() {
        val ctx = context(hero("Воин", null), hero("Страж", weak), hero("Лучник", strong))
        val c = choice(ctx)
        assertEquals("Воин", c.recipient.name)
        assertEquals(Placement.EQUIP, c.placement)
        c.pick("Лучник")
        assertEquals(Placement.BACKPACK, c.placement)
        c.pick("Страж")
        assertEquals(Placement.EQUIP, c.placement)
    }

    @Test
    fun manual_choice_holds_until_recipient_changes() {
        val c = choice(context(hero("Воин", null), hero("Страж", weak)))
        c.selectPlacement(Placement.BACKPACK)
        c.pick("Воин")
        assertEquals(Placement.BACKPACK, c.placement)
        c.pick("Страж")
        assertEquals(Placement.EQUIP, c.placement)
        c.selectPlacement(Placement.BACKPACK)
        c.pick("Воин")
        assertEquals(Placement.EQUIP, c.placement)
    }

    @Test
    fun stash_hides_placement() {
        val ctx = context(hero("Воин", null, level = 10))
        val c = choice(ctx)
        assertTrue(c.recipient.stash)
        assertNull(c.target)
        assertFalse(c.showsPlacement)
        c.pick("Воин")
        assertTrue(c.showsPlacement)
        assertEquals(Placement.BACKPACK, c.placement)
        c.pick("Тайник")
        assertFalse(c.showsPlacement)
    }

    @Test
    fun equip_list_survives_restart() {
        val ctx = context(hero("Воин", weak), hero("Страж", strong))
        val outcome = advise(ctx)
        val restored = PersistJson.outcome(PersistJson.outcome(outcome))
        assertEquals(listOf("Воин"), restored.equipFor)
        assertEquals(Placement.EQUIP, choice(ctx, restored).placement)
        val none = outcome.copy(equipFor = emptyList())
        assertEquals(emptyList<String>(), PersistJson.outcome(PersistJson.outcome(none)).equipFor)
        assertNull(PersistJson.outcome(PersistJson.outcome(outcome.copy(equipFor = null))).equipFor)
    }

    @Test
    fun missing_equip_list_is_computed_and_verdict_kept() {
        val ctx = context(hero("Воин", weak))
        val saved = AdviceOutcome(listOf(Advice(Verdict.KEEP, "Оставить", "прежний совет", "Воин")))
        val filled = AddItemChoice.withEquipFor(saved, pendant, pendant) { ctx }!!
        assertEquals(saved.advice, filled.advice)
        assertEquals(Placement.EQUIP, choice(ctx, filled).placement)

        val unknown = pendant.copy(name = "Диковина", slot = Slot.UNKNOWN, slotLabel = null)
        val blind = advise(ctx, unknown)
        assertNull(blind.equipFor)
        val picked = AddItemChoice.withEquipFor(blind, unknown, unknown.copy(slot = Slot.AMULET)) { ctx }!!
        assertEquals(listOf("Воин"), picked.equipFor)

        assertSame(filled, AddItemChoice.withEquipFor(filled, pendant, pendant) { error("не нужен") })
        assertNull(AddItemChoice.withEquipFor(null, pendant, pendant) { error("не нужен") })
        val failed = AddItemChoice.withEquipFor(saved, pendant, pendant) { error("нет базы") }
        assertEquals(Placement.BACKPACK, choice(ctx, failed).placement)
    }
}
