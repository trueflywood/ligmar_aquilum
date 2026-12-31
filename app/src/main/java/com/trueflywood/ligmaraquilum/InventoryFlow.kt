package com.trueflywood.ligmaraquilum

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewFollowUp
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsChangeAdvisor
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.inventory.AddItemChoice
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryEntry
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryFormat
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryOwner
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventorySnapshot
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventorySnapshotFactory
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryText
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryWriter
import com.trueflywood.ligmaraquilum.ligmar.inventory.Move
import com.trueflywood.ligmaraquilum.ligmar.inventory.MoveKind
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.write.ItemImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Общий сценарий инвентаря: команда → план → отдельное подтверждение → запись → новый совет.
 */
class InventoryFlow(
    private val fragment: Fragment,
    private val api: AquilumApi,
    private val onBusy: () -> Unit = {},
) {
    /** Куда показывать ход и итог. */
    interface Host {
        fun status(text: String)
        fun review(review: StatsReview?)
        fun written(outcome: InventoryWriter.Outcome) {}
    }

    private var running = false
    private var dialog: AlertDialog? = null
    val busy: Boolean get() = running || dialog != null

    private val context: Context get() = fragment.requireContext()

    fun writer(image: ItemImage? = null): InventoryWriter {
        val app = context.applicationContext
        val workspace = AdvisorSettings.workspace(app)
        val paths = CharacterRole.entries.map { AdvisorSettings.characterNotePath(app, it) }
        return InventoryWriter({ m, a -> api.call(m, a, workspace) }, paths, LigmarRepository.stashPathFromSettings(app), image)
    }

    fun destroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
    }

    private fun setRunning(value: Boolean) {
        running = value
        if (fragment.view != null) onBusy()
    }

    private fun <T> background(host: Host, text: String, work: () -> T, done: (T) -> Unit) {
        setRunning(true)
        host.status(text)
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(work) }
            setRunning(false)
            if (fragment.view == null) return@launch
            result.onSuccess(done).onFailure { notice(host, InventoryText.REFUSED, failure(it)) }
        }
    }

    private fun failure(e: Throwable) = "Не удалось выполнить действие с инвентарём: ${e.message ?: e}"

    /** Итог без плана: строка статуса и диалог, чтобы повторный отказ тоже был заметен. */
    private fun notice(host: Host, title: String, message: String) {
        val text = message.ifBlank { "Действие с инвентарём не выполнено." }
        host.status(text)
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton("Понятно", null),
        )
    }

    private fun show(builder: MaterialAlertDialogBuilder, onCancel: (() -> Unit)? = null): AlertDialog {
        val d = builder.create()
        d.setOnDismissListener {
            if (dialog === d) dialog = null
            onCancel?.invoke()
            if (fragment.view != null) onBusy()
        }
        dialog = d
        d.show()
        onBusy()
        return d
    }

    private fun available(host: Host): Boolean {
        if (busy) {
            Toast.makeText(context, "Предыдущее действие с инвентарём ещё выполняется.", Toast.LENGTH_SHORT).show()
            return false
        }
        if (!api.discover().found || !api.hasAccessPermission()) {
            notice(host, InventoryText.REFUSED, "Для изменения инвентаря нужен доступ к Aquilum.")
            return false
        }
        return true
    }

    fun moves(moves: List<Move>, host: Host, previous: ReviewFollowUp = ReviewFollowUp()) {
        if (!available(host)) return
        val w = writer()
        prepare(w, host, previous) { w.prepareMoves(moves) }
    }

    private fun prepare(
        w: InventoryWriter,
        host: Host,
        previous: ReviewFollowUp = ReviewFollowUp(),
        work: () -> InventoryWriter.Preparation,
    ) {
        background(host, "Готовлю план изменений…", work) { prep ->
            when (prep) {
                is InventoryWriter.Preparation.Ready -> confirm(w, prep.plan, host, previous)
                is InventoryWriter.Preparation.Nothing -> notice(host, InventoryText.NOTHING, prep.message)
                is InventoryWriter.Preparation.Refused -> notice(host, InventoryText.REFUSED, prep.message)
            }
        }
    }

    private fun confirm(w: InventoryWriter, plan: InventoryWriter.Plan, host: Host, previous: ReviewFollowUp) {
        var confirmed = false
        host.status("")
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(InventoryText.TITLE)
                .setMessage(InventoryText.plan(plan))
                .setNegativeButton(R.string.save_item_cancel, null)
                .setPositiveButton(R.string.save_item_confirm) { _, _ ->
                    confirmed = true
                    write(w, plan, host, previous)
                },
        ) {
            if (!confirmed && fragment.view != null) host.status(fragment.getString(R.string.save_item_cancelled))
        }
    }

    private fun write(w: InventoryWriter, plan: InventoryWriter.Plan, host: Host, previous: ReviewFollowUp) {
        if (fragment.view == null || running) return
        val app = context.applicationContext
        setRunning(true)
        host.status("Записываю изменения в Aquilum…")
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(NonCancellable + Dispatchers.IO) {
                runCatching { w.commit(plan) }.getOrElse {
                    InventoryWriter.Outcome(false, emptyList(), failure(it), touched = true)
                }
            }
            val text = InventoryText.outcome(outcome)
            if (!outcome.ok) {
                if (outcome.touched && fragment.view != null) host.written(outcome)
                setRunning(false)
                if (fragment.view != null) notice(host, InventoryText.REFUSED, text) else host.status(text)
                return@launch
            }
            host.status("$text\n\nПересчитываю советы…")
            val review = withContext(Dispatchers.IO) {
                runCatching {
                    AdviceSnapshotLoader.reload(app, api)
                    val ctx = adviceContext(app, api)
                    val advisor = StatsChangeAdvisor()
                    advisor.nextStepAfterMove(plan.scope, ctx, previous, possible(w, advisor, ctx))
                }
            }
            if (fragment.view != null) host.written(outcome)
            setRunning(false)
            review.onSuccess {
                host.status(text)
                host.review(it)
            }.onFailure {
                host.status("$text\n\nНе удалось пересчитать советы: ${it.message ?: it}")
            }
        }
    }

    /** Добавление предмета со скриншота. [advised] — предмет, по которому дан совет. */
    fun add(item: ParsedItem, outcome: AdviceOutcome?, host: Host, image: ItemImage?, advised: ParsedItem = item) {
        if (!available(host)) return
        val w = writer(image)
        val app = context.applicationContext
        val fallback = AdvisorSettings.selectedCharacter(context).displayName
        val askSlot = InventoryWriter.needsSlot(item) && item.aquilumNotePath == null
        fun complete(added: ParsedItem) = AddItemChoice.withEquipFor(outcome, advised, added) { adviceContext(app, api) }
        background(host, "Читаю инвентарь…", {
            val snap = AdviceSnapshotLoader.current(app, api)
            InventorySnapshotFactory.fromAdvice(snap) to if (askSlot) outcome else complete(item)
        }) { (snapshot, known) ->
            host.status("")
            if (askSlot) {
                val slots = InventoryWriter.gearSlots
                choose("Слот предмета", slots.map { it.second }) { i ->
                    val (slot, label) = slots[i]
                    val added = item.copy(slot = slot, slotLabel = label)
                    if (outcome?.equipFor != null || outcome?.advice.isNullOrEmpty()) {
                        chooseRecipient(w, added, AddItemChoice(snapshot, outcome, fallback), host)
                    } else {
                        background(host, "Читаю инвентарь…", { complete(added) }) { fresh ->
                            host.status("")
                            chooseRecipient(w, added, AddItemChoice(snapshot, fresh, fallback), host)
                        }
                    }
                }
            } else {
                chooseRecipient(w, item, AddItemChoice(snapshot, known, fallback), host)
            }
        }
    }

    private fun chooseRecipient(w: InventoryWriter, item: ParsedItem, choice: AddItemChoice, host: Host) {
        if (choice.owners.isEmpty()) {
            notice(host, InventoryText.REFUSED, choice.problem ?: "Нет карточек персонажей и тайника.")
            return
        }
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle("Добавить «${item.name}»")
                .setView(ScrollView(context).apply { addView(AddItemForm(context, choice).view) })
                .setNegativeButton(R.string.save_item_cancel, null)
                .setPositiveButton("Далее") { _, _ ->
                    val p = choice.placement
                    val target = choice.target
                    prepare(w, host) { w.prepareAdd(item, target, p) }
                },
        )
    }

    /** Ручное действие над вещью из списка. */
    fun manual(snapshot: InventorySnapshot, owner: InventoryOwner, entry: InventoryEntry, host: Host) {
        if (!available(host)) return
        val others = snapshot.characters.filter { it.problem == null && it.path != owner.path }
        val ref = entry.ref
        val actions = ArrayList<Pair<String, () -> Unit>>()
        fun go(kind: MoveKind, target: String? = null) = moves(listOf(Move(kind, ref, target)), host)
        fun pick(title: String, kind: MoveKind) {
            if (others.isEmpty()) {
                notice(host, InventoryText.REFUSED, "Нет другого персонажа.")
                return
            }
            choose(title, others.map { "${it.name} (${it.used}/${InventoryFormat.CAPACITY})" }) { go(kind, others[it].path) }
        }
        when (ref.place) {
            Place.EQUIPPED -> {
                actions += "Снять в рюкзак" to { go(MoveKind.UNEQUIP) }
                actions += "В тайник" to { go(MoveKind.STASH) }
                actions += "Снять и отдать…" to { pick("Кому отдать", MoveKind.GIVE) }
                actions += "Снять и продать" to { go(MoveKind.SELL) }
            }
            Place.BACKPACK -> {
                actions += "Надеть" to { go(MoveKind.EQUIP, owner.path) }
                actions += "В тайник" to { go(MoveKind.STASH) }
                actions += "Отдать…" to { pick("Кому отдать", MoveKind.GIVE) }
                actions += "Продать" to { go(MoveKind.SELL) }
            }
            Place.STASH -> {
                actions += "Достать в рюкзак…" to { pick("Кому достать", MoveKind.TAKE) }
                actions += "Достать и продать…" to { pick("Кто продаёт", MoveKind.SELL) }
            }
        }
        choose(entry.cells.label, actions.map { it.first }) { actions[it].second() }
    }

    private fun choose(title: String, labels: List<String>, onPick: (Int) -> Unit) {
        var picked = -1
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setItems(labels.toTypedArray()) { _, i -> picked = i }
                .setNegativeButton(R.string.save_item_cancel, null),
        ) {
            if (picked >= 0 && fragment.view != null) onPick(picked)
        }
    }

    /** Один совет и кнопка его исполнения. Следующий совет появится после пересчёта. */
    fun renderReview(container: LinearLayout, saved: StatsReview, host: Host) {
        container.removeAllViews()
        val review = StatsChangeAdvisor.restored(saved)
        if (!review.hasActions) {
            container.addView(text(review.format()))
            return
        }
        if (review.changes.isNotEmpty()) container.addView(text("Изменено: ${review.changes.joinToString(", ")}."))
        val advice = review.advice.single()
        container.addView(text(advice.format()).apply { setPadding(0, dp(8), 0, dp(4)) })
        val move = advice.move ?: return
        val run = MaterialButton(context).apply {
            text = "Выполнить"
            setOnClickListener { moves(listOf(move), host, review.followUp) }
        }
        container.addView(run, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun text(value: String) = TextView(context).apply { text = value }

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    companion object {
        /** Проверка выполнимости по правилам плана; если базу не прочитать — по снимку совета. */
        fun possible(w: InventoryWriter, advisor: StatsChangeAdvisor, ctx: AdviceContext): (List<Move>) -> Move? =
            { moves -> runCatching { w.firstPossible(moves) }.getOrElse { advisor.possibleIn(ctx)(moves) } }

        fun adviceContext(app: Context, api: AquilumApi): AdviceContext =
            AdviceSnapshotLoader.adviceContext(app, api)
    }
}
