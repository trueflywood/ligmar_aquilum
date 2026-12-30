package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteFormat
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteWriter
import com.trueflywood.ligmaraquilum.ligmar.write.ItemSaveText

object InventoryText {
    const val TITLE = "Записать план в Aquilum?"
    const val REFUSED = "Действие не выполнено"
    const val NOTHING = "Записывать нечего"

    fun label(ref: ItemRef): String {
        val q = InventoryFormat.plain(ref.quality)
        return if (q.isEmpty()) ref.name else "${ref.name} ($q)"
    }

    fun plan(plan: InventoryWriter.Plan): String = buildString {
        plan.steps.forEachIndexed { i, step ->
            appendLine("${i + 1}. ${step.description}")
            for (w in step.writes) appendLine("   ${w.description}")
        }
        val add = plan.request as? InventoryWriter.Request.Add
        if (add != null) {
            val v = ItemNoteFormat.variantOf(add.item)
            appendLine()
            appendLine("Параметры: ${v.parameters}")
            appendLine("Требования: ${v.requirements.ifBlank { "не распознаны" }}")
            plan.image?.let { appendLine(ItemSaveText.imagePlan(it)) }
        }
        if (plan.warnings.isNotEmpty()) {
            appendLine()
            plan.warnings.forEach { appendLine("Внимание: $it") }
        }
        plan.stopped?.let {
            appendLine()
            appendLine("Остановка. $it")
        }
    }.trim()

    fun outcome(o: InventoryWriter.Outcome): String = buildString {
        if (o.ok) {
            appendLine("Записано в Aquilum:")
        } else {
            appendLine(o.error ?: "Запись не выполнена.")
            if (o.done.isNotEmpty()) {
                appendLine()
                appendLine("Уже сделано:")
            } else if (!o.touched) {
                appendLine(if (o.image?.created == true) "Заметки не изменены." else "Ничего не записано.")
            }
        }
        o.done.forEachIndexed { i, d -> appendLine("${i + 1}. $d") }
        o.image?.takeIf { o.ok || it.created }?.let { appendLine(ItemSaveText.imageOutcome(it)) }
        when (val s = o.sync) {
            ItemNoteWriter.Sync.Done -> append("Синхронизация Aquilum завершена.")
            is ItemNoteWriter.Sync.Failed -> append("Синхронизация Aquilum не выполнена: ${s.reason}")
            else -> Unit
        }
    }.trim()

    /** Получатель нового предмета по совету: путь карточки или null для тайника. */
    fun defaultRecipient(advice: Advice?, snapshot: InventorySnapshot, fallback: String): String? {
        val chars = snapshot.characters.filter { it.problem == null }
        if (advice?.verdict == Verdict.STASH && snapshot.stash?.problem == null && snapshot.stash != null) return null
        return (findCharacter(advice?.whomOrWhere, chars) ?: findCharacter(fallback, chars) ?: chars.firstOrNull())?.path
    }

    /** Персонаж инвентаря по имени из совета. */
    internal fun findCharacter(name: String?, chars: List<InventoryOwner>): InventoryOwner? {
        if (name.isNullOrBlank()) return null
        chars.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it }
        val k = LigmarClassMatcher.normalizeClassToken(name) ?: return null
        return chars.firstOrNull { LigmarClassMatcher.normalizeClassToken(it.name) == k }
    }
}
