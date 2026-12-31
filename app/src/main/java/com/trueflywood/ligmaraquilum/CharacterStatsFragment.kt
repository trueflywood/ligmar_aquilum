package com.trueflywood.ligmaraquilum

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsBefore
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsChangeAdvisor
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryWriter
import com.trueflywood.ligmaraquilum.ligmar.persist.ScreenStateStore
import com.trueflywood.ligmaraquilum.ligmar.write.CharacterStat
import com.trueflywood.ligmaraquilum.ligmar.write.CharacterStatsDraft
import com.trueflywood.ligmaraquilum.ligmar.write.CharacterStatsFormat
import com.trueflywood.ligmaraquilum.ligmar.write.CharacterStatsText
import com.trueflywood.ligmaraquilum.ligmar.write.CharacterStatsWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Страница правки уровня и характеристик персонажей. */
class CharacterStatsFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var tabs: TabLayout
    private lateinit var cardPath: TextView
    private lateinit var message: TextView
    private lateinit var rows: LinearLayout
    private lateinit var header: View
    private lateinit var actions: View
    private lateinit var save: Button
    private lateinit var reset: Button
    private lateinit var status: TextView
    private lateinit var reload: Button
    private lateinit var reviewTitle: TextView
    private lateinit var review: TextView
    private lateinit var reviewList: LinearLayout
    private lateinit var flow: InventoryFlow
    private var shownReview: StatsReview? = null

    private class Tab(loaded: CharacterStatsWriter.Loaded) {
        val draft = (loaded as? CharacterStatsWriter.Loaded.Card)?.let(::CharacterStatsDraft)
        val problem = (loaded as? CharacterStatsWriter.Loaded.Unavailable)?.message
        var status: String? = null
        var review: String? = null
        var advice: StatsReview? = null
    }

    private class Row(
        val stat: CharacterStat,
        val minus: Button,
        val value: EditText,
        val plus: Button,
        val note: TextView,
        val total: TextView,
    )

    private val state = mutableMapOf<CharacterRole, Tab>()
    private val rowViews = mutableListOf<Row>()
    private var selected = CharacterRole.WARRIOR
    private var writer: CharacterStatsWriter? = null
    private var pageProblem: String? = null
    private var busy = false
    private var binding = false
    private var dialog: AlertDialog? = null

    private val requestAccess = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!isAdded || view == null) return@registerForActivityResult
        if (granted) loadAll() else showPageProblem(getString(R.string.permission_why))
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_character_stats, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyInsets(view.findViewById(R.id.characterStatsRoot))
        api = AquilumApi(requireContext().applicationContext)
        tabs = view.findViewById(R.id.characterTabs)
        cardPath = view.findViewById(R.id.characterCardPath)
        message = view.findViewById(R.id.characterStatsMessage)
        rows = view.findViewById(R.id.characterStatRows)
        header = view.findViewById(R.id.characterStatsHeader)
        actions = view.findViewById(R.id.characterStatsActions)
        save = view.findViewById(R.id.saveCharacterStats)
        reset = view.findViewById(R.id.resetCharacterStats)
        status = view.findViewById(R.id.characterStatsStatus)
        reload = view.findViewById(R.id.reloadCharacterStats)
        reviewTitle = view.findViewById(R.id.characterReviewTitle)
        review = view.findViewById(R.id.characterReview)
        reviewList = view.findViewById(R.id.characterReviewList)
        shownReview = null
        flow = InventoryFlow(this, api) { if (view != null) refreshControls() }

        state.clear()
        busy = false
        selected = CharacterRole.fromId(savedInstanceState?.getString(KEY_SELECTED))
            ?: AdvisorSettings.selectedCharacter(requireContext())

        tabs.removeAllTabs()
        for (role in CharacterRole.entries) {
            tabs.addTab(tabs.newTab().setText(role.displayName).setTag(role), role == selected)
        }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                selected = tab.tag as CharacterRole
                render()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        save.setOnClickListener { requestSave() }
        reset.setOnClickListener {
            val tab = state[selected] ?: return@setOnClickListener
            tab.draft?.reset()
            tab.status = null
            render()
        }
        reload.setOnClickListener { reloadSelected() }
        loadAll()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SELECTED, selected.id)
    }

    override fun onDestroyView() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
        flow.destroy()
        shownReview = null
        rowViews.clear()
        super.onDestroyView()
    }

    private fun loadAll() {
        if (busy) return
        val context = requireContext()
        val workspace = AdvisorSettings.workspace(context)
        val configured = CharacterRole.entries.associateWith { AdvisorSettings.characterNotePath(context, it) }
        val client = api
        val current = CharacterStatsWriter { method, arguments -> client.call(method, arguments, workspace) }
        writer = current
        val saved = AdviceSnapshotLoader.restore(context)
        if (saved != null) {
            state.clear()
            pageProblem = null
            tabsFromSnapshot(saved, configured).forEach { (role, card) -> state[role] = Tab(card) }
            restoreSavedReviews()
            render()
            return
        }
        if (!api.discover().found) {
            showPageProblem(getString(R.string.character_stats_no_aquilum))
            return
        }
        if (!api.hasAccessPermission()) {
            showPageProblem(getString(R.string.permission_why))
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        state.clear()
        pageProblem = getString(R.string.character_stats_loading)
        busy = true
        render()
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { AdviceSnapshotLoader.current(context, api) }
            }
            busy = false
            loaded.onSuccess { snap ->
                pageProblem = null
                tabsFromSnapshot(snap, configured).forEach { (role, card) -> state[role] = Tab(card) }
                restoreSavedReviews()
            }.onFailure { error ->
                pageProblem = error.message ?: error.toString()
            }
            render()
        }
    }

    private fun tabsFromSnapshot(
        snap: com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshot,
        configured: Map<CharacterRole, String>,
    ): Map<CharacterRole, CharacterStatsWriter.Loaded> {
        return CharacterRole.entries.associateWith { role ->
            val path = configured[role]?.trim().orEmpty().ifEmpty {
                snap.characterPaths.firstOrNull {
                    it.substringAfterLast('/').removeSuffix(".md") == role.displayName
                }.orEmpty()
            }
            val markdown = snap.notes[path]
            if (path.isEmpty() || markdown == null) {
                CharacterStatsWriter.Loaded.Unavailable("Карточка «${role.displayName}» не прочитана.")
            } else {
                when (val reading = CharacterStatsFormat.read(markdown, path)) {
                    is CharacterStatsFormat.Reading.Ok -> CharacterStatsWriter.Loaded.Card(path, reading.fields)
                    is CharacterStatsFormat.Reading.Unsupported ->
                        CharacterStatsWriter.Loaded.Unavailable("${reading.reason} Карточку нельзя безопасно изменить: $path")
                }
            }
        }
    }

    private fun reloadSelected() {
        if (busy || dialog != null || flow.busy) return
        val role = selected
        val current = writer
        if (current == null || state.isEmpty()) {
            loadAll()
            return
        }
        val path = state[role]?.draft?.card?.path
        val context = requireContext()
        val configured = CharacterRole.entries.associateWith { AdvisorSettings.characterNotePath(context, it) }
        busy = true
        refreshControls()
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    if (path != null) {
                        val markdown = LigmarRepository(api).readNoteMarkdown(path).value
                            ?: error("Не удалось прочитать $path")
                        val card = when (val reading = CharacterStatsFormat.read(markdown, path)) {
                            is CharacterStatsFormat.Reading.Ok ->
                                CharacterStatsWriter.Loaded.Card(path, reading.fields)
                            is CharacterStatsFormat.Reading.Unsupported ->
                                CharacterStatsWriter.Loaded.Unavailable(
                                    "${reading.reason} Карточку нельзя безопасно изменить: $path",
                                )
                        }
                        card to markdown
                    } else {
                        current.load(configured).getValue(role) to null
                    }
                }
            }
            busy = false
            val (card, markdown) = loaded.getOrElse {
                CharacterStatsWriter.Loaded.Unavailable(it.message ?: it.toString()) to null
            }
            state[role] = Tab(card)
            if (card is CharacterStatsWriter.Loaded.Card && markdown != null) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val updated = com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshots.replaceCard(
                            stateRoot,
                            card.path,
                            markdown,
                        )
                        if (updated != null) {
                            val enriched = LigmarRepository(api).enrichReservePeers(updated.context)
                            com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshots.replace(
                                stateRoot,
                                updated.copy(context = enriched),
                            )
                        }
                    }
                }
            }
            render()
        }
    }

    private val stateRoot: java.io.File get() = requireContext().applicationContext.filesDir

    /** Советы после сохранения и перемещения прошлого запуска — по вкладкам персонажей. */
    private fun restoreSavedReviews() {
        val saved = ScreenStateStore.loadCharacterStats(stateRoot)
        for ((role, tab) in state) {
            val s = saved[role.id] ?: continue
            tab.status = s.status
            tab.advice = s.advice
            tab.review = if (s.advice != null && s.review != getString(R.string.inventory_review_note)) {
                getString(R.string.character_review_note)
            } else {
                s.review
            }
        }
    }

    private fun saveReviews() {
        if (state.isEmpty()) return
        ScreenStateStore.saveCharacterStats(
            stateRoot,
            state.mapKeys { it.key.id }.mapValues { (_, tab) ->
                ScreenStateStore.CharacterStatsTabState(tab.status, tab.review, tab.advice)
            },
        )
    }

    private fun showPageProblem(text: String) {
        state.clear()
        pageProblem = text
        render()
    }

    private fun render() {
        refreshTabTitles()
        rows.removeAllViews()
        rowViews.clear()
        val tab = state[selected]
        val draft = tab?.draft
        show(cardPath, draft?.card?.path)
        show(message, if (tab == null) pageProblem else tab.problem)
        actions.visibility = if (draft == null) View.GONE else View.VISIBLE
        header.visibility = actions.visibility
        if (draft != null) {
            val inflater = LayoutInflater.from(requireContext())
            for (stat in CharacterStat.entries) {
                val view = inflater.inflate(R.layout.item_character_stat, rows, false)
                view.findViewById<TextView>(R.id.statLabel).text = stat.label
                val row = Row(
                    stat,
                    view.findViewById(R.id.statMinus),
                    view.findViewById(R.id.statValue),
                    view.findViewById(R.id.statPlus),
                    view.findViewById(R.id.statNote),
                    view.findViewById(R.id.statTotal),
                )
                row.minus.contentDescription = getString(R.string.character_stats_decrease, stat.label)
                row.plus.contentDescription = getString(R.string.character_stats_increase, stat.label)
                row.value.contentDescription = stat.label
                setValue(row, draft.value(stat)?.toString().orEmpty())
                row.minus.setOnClickListener { step(draft, row, -1) }
                row.plus.setOnClickListener { step(draft, row, 1) }
                row.value.doAfterTextChanged { text ->
                    if (binding) return@doAfterTextChanged
                    draft.type(stat, text?.toString().orEmpty())
                    refreshControls()
                }
                rows.addView(view)
                rowViews += row
            }
        }
        refreshControls()
    }

    private fun step(draft: CharacterStatsDraft, row: Row, delta: Int) {
        draft.step(row.stat, delta)
        setValue(row, draft.value(row.stat)?.toString().orEmpty())
        refreshControls()
    }

    private fun setValue(row: Row, text: String) {
        binding = true
        row.value.setText(text)
        row.value.setSelection(text.length)
        binding = false
    }

    private fun refreshControls() {
        val tab = state[selected]
        val draft = tab?.draft
        val locked = busy || dialog != null || flow.busy
        if (draft != null) {
            for (row in rowViews) {
                val stat = row.stat
                val field = draft.card.fields.byStat[stat]
                val value = draft.value(stat)
                val editable = value != null && !locked
                row.value.isEnabled = editable
                row.minus.isEnabled = editable && value!! > stat.min
                row.plus.isEnabled = editable && value!! < stat.max
                val total = draft.total(stat)
                row.total.text = when {
                    stat == CharacterStat.LEVEL -> ""
                    total == null -> "—"
                    else -> total.toString()
                }
                row.total.contentDescription = total?.let {
                    getString(R.string.character_stats_total_description, stat.label, it)
                }
                val original = draft.original[stat]
                show(
                    row.note,
                    when {
                        field is CharacterStatsFormat.Field.Unavailable -> field.reason
                        draft.isInvalid(stat) -> getString(R.string.character_stats_range, stat.min, stat.max)
                        original != null && value != original -> getString(R.string.character_stats_was, original)
                        else -> null
                    },
                )
            }
            save.isEnabled = !locked && draft.canSave
            reset.isEnabled = !locked && (draft.hasChanges || draft.hasInvalid)
        }
        reload.isEnabled = !locked
        show(status, tab?.status)
        reviewTitle.visibility = if (tab?.review == null) View.GONE else View.VISIBLE
        show(review, tab?.review)
        val advice = tab?.advice
        if (advice !== shownReview) {
            shownReview = advice
            reviewList.removeAllViews()
            if (advice != null) flow.renderReview(reviewList, advice, host(selected))
        }
        reviewList.visibility = if (advice == null) View.GONE else View.VISIBLE
        refreshTabTitles()
        if (!busy) saveReviews()
    }

    private fun refreshTabTitles() {
        for (i in 0 until tabs.tabCount) {
            val tab = tabs.getTabAt(i) ?: continue
            val role = tab.tag as CharacterRole
            val dirty = state[role]?.draft?.hasChanges == true
            val title = if (dirty) "${role.displayName} •" else role.displayName
            if (tab.text != title) tab.text = title
        }
    }

    /** Только проверка карточки. Запись начинается лишь по кнопке «Записать» в диалоге. */
    private fun requestSave() {
        if (busy || dialog != null || flow.busy) return
        val role = selected
        val tab = state[role] ?: return
        val draft = tab.draft ?: return
        val current = writer ?: return
        if (!draft.canSave) return
        val wanted = draft.values
        busy = true
        tab.status = getString(R.string.character_stats_checking)
        refreshControls()
        viewLifecycleOwner.lifecycleScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                runCatching { current.prepare(role.displayName, draft.card.path, draft.original, wanted) }
            }
            busy = false
            prepared.onSuccess { result ->
                when (result) {
                    is CharacterStatsWriter.Preparation.Ready -> confirmSave(current, role, tab, result.plan)
                    is CharacterStatsWriter.Preparation.Refused -> tab.status = result.message
                }
            }.onFailure { error ->
                tab.status = getString(R.string.character_stats_failed, error.message ?: error.toString())
            }
            refreshControls()
        }
    }

    private fun confirmSave(
        current: CharacterStatsWriter,
        role: CharacterRole,
        tab: Tab,
        plan: CharacterStatsWriter.Plan,
    ) {
        var confirmed = false
        val created = MaterialAlertDialogBuilder(requireContext())
            .setTitle(CharacterStatsText.TITLE)
            .setMessage(CharacterStatsText.message(plan))
            .setNegativeButton(R.string.save_item_cancel, null)
            .setPositiveButton(R.string.save_item_confirm) { _, _ ->
                confirmed = true
                write(current, role, tab, plan)
            }
            .setOnDismissListener {
                dialog = null
                if (!confirmed) tab.status = getString(R.string.save_item_cancelled)
                if (view != null) refreshControls()
            }
            .create()
        dialog = created
        created.show()
    }

    private fun write(
        current: CharacterStatsWriter,
        role: CharacterRole,
        tab: Tab,
        plan: CharacterStatsWriter.Plan,
    ) {
        if (!isAdded || view == null || busy) return
        busy = true
        tab.status = getString(R.string.character_stats_writing)
        refreshControls()
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) { runCatching { current.commit(plan) } }
            val snap = if (outcome.getOrNull() is CharacterStatsWriter.Outcome.Saved) {
                withContext(Dispatchers.IO) { runCatching { AdviceSnapshotLoader.reload(requireContext(), api) } }
            } else {
                null
            }
            busy = false
            val text = outcome.fold(
                onSuccess = CharacterStatsText::outcome,
                onFailure = { getString(R.string.character_stats_failed, it.message ?: it.toString()) },
            )
            if (snap?.isSuccess == true) {
                val configured = CharacterRole.entries.associateWith {
                    AdvisorSettings.characterNotePath(requireContext(), it)
                }
                tabsFromSnapshot(snap.getOrThrow(), configured).forEach { (r, card) ->
                    val old = state[r]
                    state[r] = Tab(card).also {
                        it.status = if (r == role) text else old?.status
                        it.review = old?.review
                        it.advice = old?.advice
                    }
                }
            } else {
                tab.status = text
            }
            render()
            val next = state[role] ?: tab
            if (outcome.getOrNull() is CharacterStatsWriter.Outcome.Saved) {
                if (snap?.isSuccess == true) {
                    showReview(role, next, plan)
                } else {
                    next.status = "$text\n\nНе удалось перечитать снимок: ${snap?.exceptionOrNull()?.message ?: "нет данных"}"
                    render()
                }
            }
        }
    }

    /** Советы после сохранения. Считает по снимку и ничего в базу не пишет. */
    private fun showReview(role: CharacterRole, tab: Tab, plan: CharacterStatsWriter.Plan) {
        val app = requireContext().applicationContext
        val client = api
        val inventory = flow.writer()
        tab.review = getString(R.string.character_review_loading)
        refreshControls()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val context = AdviceSnapshotLoader.adviceContext(app, client)
                    val card = context.characters.firstOrNull { it.notePath == plan.path }
                        ?: context.characters.firstOrNull { it.name == plan.path.substringAfterLast('/').removeSuffix(".md") }
                        ?: error("карточка ${plan.path} не прочитана")
                    val before = StatsBefore(
                        level = plan.original[CharacterStat.LEVEL],
                        base = plan.original.filterKeys { it != CharacterStat.LEVEL }.mapKeys { it.key.label },
                    )
                    val ctx = context
                    val advisor = StatsChangeAdvisor()
                    advisor.nextStep(card.name, before, ctx, InventoryFlow.possible(inventory, advisor, ctx))
                        ?: error("персонаж не найден")
                }
            }
            if (state[role] !== tab) return@launch
            result.onSuccess {
                if (it.hasActions) {
                    tab.review = getString(R.string.character_review_note)
                    tab.advice = it
                } else {
                    tab.review = it.format()
                }
            }.onFailure {
                tab.review = getString(R.string.character_review_failed, it.message ?: it.toString())
            }
            refreshControls()
        }
    }

    private fun host(role: CharacterRole) = object : InventoryFlow.Host {
        override fun status(text: String) {
            val tab = state[role] ?: return
            tab.status = text.ifEmpty { null }
            refreshControls()
        }

        override fun review(review: StatsReview?) {
            val tab = state[role] ?: return
            tab.review = getString(R.string.inventory_review_note)
            tab.advice = review
            refreshControls()
        }

        override fun written(outcome: InventoryWriter.Outcome) {
            val current = writer ?: return
            for (tab in state.values) {
                tab.review = null
                tab.advice = null
            }
            refreshControls()
            viewLifecycleOwner.lifecycleScope.launch {
                val snap = AdviceSnapshotLoader.restore(requireContext())
                if (snap != null) {
                    val configured = CharacterRole.entries.associateWith {
                        AdvisorSettings.characterNotePath(requireContext(), it)
                    }
                    tabsFromSnapshot(snap, configured).forEach { (r, card) ->
                        val old = state[r] ?: return@forEach
                        state[r] = Tab(card).also {
                            it.status = old.status
                            it.review = old.review
                            it.advice = old.advice
                        }
                    }
                }
                render()
            }
        }
    }

    private fun show(target: TextView, text: String?) {
        target.text = text.orEmpty()
        target.visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private fun applyInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private companion object {
        const val KEY_SELECTED = "selected_character"
    }
}
