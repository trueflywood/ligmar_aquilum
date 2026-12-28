package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteFormat
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteWriter

object InventoryText {
    const val TITLE = "Записать план в Aquilum?"
    const val REFUSED = "Действие не выполнено"
    const val NOTHING = "Записывать нечего"
    const val NEEDS_REPLACEMENT = "Сначала нужна замена"

    fun label(ref: ItemRef): String {
        val q = InventoryFormat.plain(ref.quality)
        return if (q.isEmpty()) ref.name else "${ref.name} ($q)"
    }

    /** Выбранный пункт [dependent] ждёт замены из невыбранного пункта [replacement]. Номера с 1. */
    data class MissingReplacement(val dependent: Int, val replacement: Int)

    fun missingReplacements(review: StatsReview, chosen: Collection<Int>): List<MissingReplacement> =
        chosen.sorted().mapNotNull { n ->
            val move = review.advice.getOrNull(n - 1)?.move ?: return@mapNotNull null
            val next = move.replacement?.takeIf { move.afterReplacement } ?: return@mapNotNull null
            val at = review.advice.indexOfFirst { a ->
                val m = a.move ?: return@indexOfFirst false
                m.item.key == next.key && m.target == move.item.path &&
                    (m.kind == MoveKind.EQUIP || (m.kind == MoveKind.GIVE && m.thenEquip))
            } + 1
            if (at == 0 || at >= n || at in chosen) null else MissingReplacement(n, at)
        }

    fun replacementNotice(review: StatsReview, missing: List<MissingReplacement>): String =
        missing.joinToString("\n\n") { (d, r) ->
            val old = review.advice[d - 1]
            val new = review.advice[r - 1]
            "Пункт $d действует после замены «${old.item}» на «${new.item}», когда прежняя вещь окажется в рюкзаке. " +
                "Отметьте также пункт $r: ${new.action}: ${new.item}."
        }

    fun addReplacementLabel(missing: List<MissingReplacement>): String {
        val numbers = missing.map { it.replacement }.distinct().sorted()
        return if (numbers.size == 1) "Добавить пункт ${numbers.single()}" else "Добавить пункты ${numbers.joinToString(", ")}"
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
                append("Ничего не записано.")
            }
        }
        o.done.forEachIndexed { i, d -> appendLine("${i + 1}. $d") }
        when (val s = o.sync) {
            ItemNoteWriter.Sync.Done -> append("Синхронизация Aquilum завершена.")
            is ItemNoteWriter.Sync.Failed -> append("Синхронизация Aquilum не выполнена: ${s.reason}")
            else -> Unit
        }
    }.trim()

    /** Получатель нового предмета по совету: путь карточки или null для тайника. */
    fun defaultRecipient(advice: Advice?, snapshot: InventorySnapshot, fallback: String): String? {
        val chars = snapshot.characters.filter { it.problem == null }
        fun find(name: String?): InventoryOwner? {
            if (name.isNullOrBlank()) return null
            chars.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it }
            val k = LigmarClassMatcher.normalizeClassToken(name) ?: return null
            return chars.firstOrNull { LigmarClassMatcher.normalizeClassToken(it.name) == k }
        }
        if (advice?.verdict == Verdict.STASH && snapshot.stash?.problem == null && snapshot.stash != null) return null
        return (find(advice?.whomOrWhere) ?: find(fallback) ?: chars.firstOrNull())?.path
    }
}
