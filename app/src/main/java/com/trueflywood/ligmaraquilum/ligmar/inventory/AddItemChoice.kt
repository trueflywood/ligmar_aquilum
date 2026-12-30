package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewItems
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem

/**
 * Выбор в окне добавления предмета: получатель и место «Надеть» / «В рюкзак».
 * Место подставляется по совету для получателя. Ручной выбор держится до смены получателя.
 */
class AddItemChoice(snapshot: InventorySnapshot, outcome: AdviceOutcome?, fallback: String) {
    val owners: List<InventoryOwner> = snapshot.owners.filter { it.problem == null }

    /** Почему список получателей пуст. */
    val problem: String? = snapshot.owners.firstNotNullOfOrNull { it.problem }

    private val characters = owners.filter { !it.stash }

    private val equipPaths: Set<String> = run {
        val advice = outcome?.advice?.firstOrNull()
        val names = outcome?.equipFor
            ?: listOfNotNull(advice?.takeIf { it.verdict == Verdict.EQUIP }?.whomOrWhere)
        names.mapNotNull { InventoryText.findCharacter(it, characters)?.path }.toSet()
    }

    var index: Int = run {
        val preset = InventoryText.defaultRecipient(outcome?.advice?.firstOrNull(), snapshot, fallback)
        owners.indexOfFirst { if (preset == null) it.stash else it.path == preset }.coerceAtLeast(0)
    }
        private set

    val recipient: InventoryOwner get() = owners[index]

    /** Путь карточки получателя или null для тайника. */
    val target: String? get() = if (recipient.stash) null else recipient.path

    /** Для тайника место не выбирается. */
    val showsPlacement: Boolean get() = !recipient.stash

    var placement: Placement = advised(recipient)
        private set

    fun selectRecipient(i: Int) {
        if (i == index || i !in owners.indices) return
        index = i
        placement = advised(recipient)
    }

    fun selectPlacement(p: Placement) {
        if (showsPlacement && p in PLACEMENTS) placement = p
    }

    private fun advised(owner: InventoryOwner): Placement =
        if (!owner.stash && owner.path in equipPaths) Placement.EQUIP else Placement.BACKPACK

    companion object {
        val PLACEMENTS = listOf(Placement.EQUIP, Placement.BACKPACK)

        /**
         * Дополняет совет списком персонажей, которым вещь стоит надеть, если его нет:
         * совет сохранён прежней версией или слот стал известен только при добавлении.
         * [advised] — предмет, по которому дан совет; [added] — предмет с выбранным слотом.
         * Показанный вердикт и получатель остаются прежними.
         */
        fun withEquipFor(
            outcome: AdviceOutcome?,
            advised: ParsedItem,
            added: ParsedItem,
            context: () -> AdviceContext,
        ): AdviceOutcome? {
            if (outcome == null || outcome.advice.isEmpty() || outcome.equipFor != null) return outcome
            val slot = added.aquilumNotePath?.let(InventoryPlanner::catalogSlot)?.takeIf { it in ReviewItems.GEAR_SLOTS }
                ?: added.slot
            val item = if (slot in ReviewItems.GEAR_SLOTS && InventoryWriter.needsSlot(advised)) {
                advised.copy(slot = slot, slotLabel = ReviewItems.slotLabel(slot))
            } else {
                advised
            }
            val fresh = runCatching { AdviceService().evaluateNewItemOutcome(item, context()).equipFor }.getOrNull()
            return outcome.copy(equipFor = fresh)
        }
    }
}
