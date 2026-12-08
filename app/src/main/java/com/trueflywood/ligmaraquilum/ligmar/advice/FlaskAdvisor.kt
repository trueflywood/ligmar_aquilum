package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.Slot

/**
 * Минимальный путь для флаконов/зелий (recommend-flask).
 * Не блокирует экипировку: пока stub с безопасным вердиктом «Оставить».
 */
class FlaskAdvisor {
    fun evaluate(trigger: AdviceTrigger, context: AdviceContext): List<Advice> {
        if (trigger !is AdviceTrigger.NewItem) return emptyList()
        val item = trigger.item
        if (!isFlask(item)) return emptyList()
        val name = item.name?.trim().orEmpty().ifBlank { "флакон" }
        val effect = item.effect?.text
            ?: item.effect?.restores?.let { "восстанавливает $it" }
            ?: item.kind
            ?: "расходник"
        val whom = context.characters.firstOrNull()?.name
        return listOf(
            Advice(
                verdict = Verdict.KEEP,
                title = "Флакон: ${Verdict.KEEP.displayName}",
                why = "«$name» ($effect). Полная логика recommend-flask ещё не портирована — " +
                    "не продавать автоматически; оставьте в рюкзаке/поясе.",
                whomOrWhere = whom,
                itemName = name,
                priority = 50,
            ),
        )
    }

    companion object {
        fun isFlask(item: ParsedItem): Boolean {
            if (item.slot == Slot.POTION) return true
            val blob = listOfNotNull(
                item.slotLabel,
                item.kind,
                item.name,
                item.effect?.text,
                item.effect?.restores,
            ).joinToString(" ").lowercase()
            return blob.contains("флакон") ||
                blob.contains("зель") ||
                blob.contains("зелье") ||
                blob.contains("порошок") ||
                item.effect != null && (
                    item.requirements.healthPowder != null ||
                        item.requirements.manaPowder != null
                    )
        }
    }
}
