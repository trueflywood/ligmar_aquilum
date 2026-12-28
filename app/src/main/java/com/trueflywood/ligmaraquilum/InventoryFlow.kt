package com.trueflywood.ligmaraquilum

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsChangeAdvisor
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryEntry
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryFormat
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryOwner
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventorySnapshot
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryText
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryWriter
import com.trueflywood.ligmaraquilum.ligmar.inventory.Move
import com.trueflywood.ligmaraquilum.ligmar.inventory.MoveKind
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.inventory.Placement
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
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

    fun writer(): InventoryWriter {
        val app = context.applicationContext
        val workspace = AdvisorSettings.workspace(app)
        val paths = CharacterRole.entries.map { AdvisorSettings.characterNotePath(app, it) }
        return InventoryWriter({ m, a -> api.call(m, a, workspace) }, paths, LigmarRepository.stashPathFromSettings(app))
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

    fun moves(moves: List<Move>, host: Host) {
        if (!available(host)) return
        val w = writer()
        prepare(w, host) { w.prepareMoves(moves) }
    }

    private fun prepare(w: InventoryWriter, host: Host, work: () -> InventoryWriter.Preparation) {
        background(host, "Готовлю план изменений…", work) { prep ->
            when (prep) {
                is InventoryWriter.Preparation.Ready -> confirm(w, prep.plan, host)
                is InventoryWriter.Preparation.Nothing -> notice(host, InventoryText.NOTHING, prep.message)
                is InventoryWriter.Preparation.Refused -> notice(host, InventoryText.REFUSED, prep.message)
            }
        }
    }

    private fun confirm(w: InventoryWriter, plan: InventoryWriter.Plan, host: Host) {
        var confirmed = false
        host.status("")
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(InventoryText.TITLE)
                .setMessage(InventoryText.plan(plan))
                .setNegativeButton(R.string.save_item_cancel, null)
                .setPositiveButton(R.string.save_item_confirm) { _, _ ->
                    confirmed = true
                    write(w, plan, host)
                },
        ) {
            if (!confirmed && fragment.view != null) host.status(fragment.getString(R.string.save_item_cancelled))
        }
    }

    private fun write(w: InventoryWriter, plan: InventoryWriter.Plan, host: Host) {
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
            if (outcome.touched) host.written(outcome)
            if (!outcome.ok) {
                setRunning(false)
                if (fragment.view != null) notice(host, InventoryText.REFUSED, text) else host.status(text)
                return@launch
            }
            host.status("$text\n\nПересчитываю советы…")
            val review = withContext(Dispatchers.IO) {
                runCatching { StatsChangeAdvisor().reviewAfterMove(plan.scope, adviceContext(app, api)) }
            }
            setRunning(false)
            review.onSuccess {
                host.status(text)
                host.review(it)
            }.onFailure {
                host.status("$text\n\nНе удалось пересчитать советы: ${it.message ?: it}")
            }
        }
    }

    /** Добавление предмета со скриншота. */
    fun add(item: ParsedItem, advice: Advice?, host: Host) {
        if (!available(host)) return
        val w = writer()
        val fallback = AdvisorSettings.selectedCharacter(context).displayName
        background(host, "Читаю инвентарь…", { w.load() }) { snapshot ->
            host.status("")
            if (InventoryWriter.needsSlot(item) && item.aquilumNotePath == null) {
                val slots = InventoryWriter.gearSlots
                choose("Слот предмета", slots.map { it.second }) { i ->
                    val (slot, label) = slots[i]
                    chooseRecipient(w, item.copy(slot = slot, slotLabel = label), advice, snapshot, fallback, host)
                }
            } else {
                chooseRecipient(w, item, advice, snapshot, fallback, host)
            }
        }
    }

    private fun chooseRecipient(
        w: InventoryWriter,
        item: ParsedItem,
        advice: Advice?,
        snapshot: InventorySnapshot,
        fallback: String,
        host: Host,
    ) {
        val owners = snapshot.owners.filter { it.problem == null }
        if (owners.isEmpty()) {
            notice(host, InventoryText.REFUSED,
                snapshot.owners.firstNotNullOfOrNull { it.problem } ?: "Нет карточек персонажей и тайника.")
            return
        }
        val preset = InventoryText.defaultRecipient(advice, snapshot, fallback)
        val box = column()
        box.addView(text("Получатель", bold = true))
        val recipients = RadioGroup(context)
        owners.forEachIndexed { i, o ->
            val label = if (o.stash) "Тайник" else "${o.name} (${o.used}/${InventoryFormat.CAPACITY})"
            recipients.addView(RadioButton(context).apply { id = 1000 + i; text = label })
        }
        val start = owners.indexOfFirst { if (preset == null) it.stash else it.path == preset }.coerceAtLeast(0)
        recipients.check(1000 + start)
        box.addView(recipients)
        val placeTitle = text("Куда", bold = true)
        box.addView(placeTitle)
        val places = RadioGroup(context)
        Placement.entries.forEachIndexed { i, p ->
            places.addView(RadioButton(context).apply { id = 2000 + i; text = p.label })
        }
        places.check(2000)
        box.addView(places)
        fun sync() {
            val stash = owners[recipients.checkedRadioButtonId - 1000].stash
            placeTitle.visibility = if (stash) View.GONE else View.VISIBLE
            places.visibility = placeTitle.visibility
        }
        recipients.setOnCheckedChangeListener { _, _ -> sync() }
        sync()
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle("Добавить «${item.name}»")
                .setView(ScrollView(context).apply { addView(box) })
                .setNegativeButton(R.string.save_item_cancel, null)
                .setPositiveButton("Далее") { _, _ ->
                    val o = owners[recipients.checkedRadioButtonId - 1000]
                    val p = Placement.entries[places.checkedRadioButtonId - 2000]
                    val target = if (o.stash) null else o.path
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

    /** Список советов с выбором пунктов для исполнения. */
    fun renderReview(container: LinearLayout, review: StatsReview, host: Host) {
        container.removeAllViews()
        if (!review.hasActions) {
            container.addView(text(review.format()))
            return
        }
        if (review.changes.isNotEmpty()) container.addView(text("Изменено: ${review.changes.joinToString(", ")}."))
        val checks = ArrayList<Pair<CheckBox, Move>>()
        val run = MaterialButton(context).apply {
            text = "Выполнить выбранные"
            isEnabled = false
        }
        review.advice.forEachIndexed { i, a ->
            val body = "${i + 1}. ${a.format()}"
            val move = a.move
            if (move == null) {
                container.addView(text(body).apply { setPadding(0, dp(8), 0, dp(4)) })
            } else {
                val box = CheckBox(context).apply {
                    text = body
                    setPadding(0, dp(8), 0, dp(4))
                    setOnCheckedChangeListener { _, _ -> run.isEnabled = checks.any { it.first.isChecked } }
                }
                checks += box to move.copy(number = i + 1)
                container.addView(box)
            }
        }
        if (checks.isNotEmpty()) {
            run.setOnClickListener {
                val chosen = checks.filter { it.first.isChecked }.map { it.second }
                if (chosen.isEmpty()) {
                    notice(host, InventoryText.REFUSED, "Не выбрано ни одного действия.")
                    return@setOnClickListener
                }
                val missing = InventoryText.missingReplacements(review, chosen.mapNotNull { it.number })
                if (missing.isEmpty()) {
                    moves(chosen, host)
                    return@setOnClickListener
                }
                if (!available(host)) return@setOnClickListener
                val text = InventoryText.replacementNotice(review, missing)
                host.status(text)
                var add = false
                show(
                    MaterialAlertDialogBuilder(context)
                        .setTitle(InventoryText.NEEDS_REPLACEMENT)
                        .setMessage(text)
                        .setNegativeButton(R.string.save_item_cancel, null)
                        .setPositiveButton(InventoryText.addReplacementLabel(missing)) { _, _ -> add = true },
                ) {
                    if (add && fragment.view != null) {
                        val extra = missing.map { it.replacement }.toSet()
                        checks.filter { it.second.number in extra }.forEach { it.first.isChecked = true }
                        moves(checks.filter { it.first.isChecked }.map { it.second }, host)
                    }
                }
            }
            container.addView(run, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun column() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
    }

    private fun text(value: String, bold: Boolean = false) = TextView(context).apply {
        text = value
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    companion object {
        fun adviceContext(app: Context, api: AquilumApi): AdviceContext {
            val paths = CharacterRole.entries.map { AdvisorSettings.characterNotePath(app, it) }
            val loaded = LigmarRepository(api).loadAdviceContext(LigmarRepository.stashPathFromSettings(app), paths)
            val ctx = loaded.value ?: error(loaded.error ?: "нет данных")
            return ctx.copy(profileByClass = AdvisorSettings.adviceProfileByClass(app))
        }
    }
}
