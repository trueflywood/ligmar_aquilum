package com.trueflywood.ligmaraquilum

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.tabs.TabLayout
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryEntry
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryFormat
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryImageLink
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryOwner
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventorySnapshot
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventorySnapshotFactory
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryWriter
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.persist.ScreenStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Список вещей персонажей и тайника с ручными перемещениями. */
class InventoryFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var icons: InventoryImageLoader
    private lateinit var flow: InventoryFlow
    private lateinit var tabs: TabLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var status: TextView
    private lateinit var reviewBox: LinearLayout
    private lateinit var items: LinearLayout
    private lateinit var reload: Button

    private var snapshot: InventorySnapshot? = null
    private var selected: String? = null
    private var loading = false
    private var renderGeneration = 0

    private var lastStatus: String? = null
    private var lastReview: StatsReview? = null
    private val stateRoot: java.io.File get() = requireContext().applicationContext.filesDir

    private val host = object : InventoryFlow.Host {
        override fun status(text: String) {
            lastStatus = text.ifEmpty { null }
            saveState()
            status.text = text
            status.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            if (text.isNotEmpty()) scroll.smoothScrollTo(0, 0)
        }

        override fun review(review: StatsReview?) {
            lastReview = review
            saveState()
            showReview(review)
        }

        override fun written(outcome: InventoryWriter.Outcome) {
            review(null)
            showSnapshot(keepStatus = true)
        }
    }

    private fun showReview(review: StatsReview?) {
            reviewBox.removeAllViews()
            if (review == null) {
                reviewBox.visibility = View.GONE
                return
            }
            reviewBox.visibility = View.VISIBLE
            reviewBox.addView(label(getString(R.string.inventory_review_note), bold = true))
            val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            reviewBox.addView(body)
            flow.renderReview(body, review, host)
    }

    private fun saveState() {
        ScreenStateStore.saveInventory(stateRoot, ScreenStateStore.InventoryState(lastStatus, lastReview))
    }

    /** Возвращает итог и советы после последнего перемещения. */
    private fun restoreSavedState() {
        val saved = ScreenStateStore.loadInventory(stateRoot) ?: return
        saved.status?.let {
            status.text = it
            status.visibility = View.VISIBLE
        }
        lastStatus = saved.status
        lastReview = saved.review
        showReview(saved.review)
    }

    private val requestAccess = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!isAdded || view == null) return@registerForActivityResult
        if (granted) load() else host.status(getString(R.string.permission_why))
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_inventory, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val root = view.findViewById<View>(R.id.inventoryRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
        api = AquilumApi(requireContext().applicationContext)
        icons = InventoryImageLoader(requireContext().applicationContext, api)
        tabs = view.findViewById(R.id.inventoryTabs)
        scroll = view.findViewById(R.id.inventoryScroll)
        status = view.findViewById(R.id.inventoryStatus)
        reviewBox = view.findViewById(R.id.inventoryPageReview)
        items = view.findViewById(R.id.inventoryItems)
        reload = view.findViewById(R.id.reloadInventory)
        flow = InventoryFlow(this, api) { reload.isEnabled = !loading && !flow.busy }
        selected = savedInstanceState?.getString(KEY_SELECTED)
        snapshot = null
        loading = false
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                selected = tab.tag as String
                render()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        reload.setOnClickListener {
            if (!flow.busy) {
                host.review(null)
                icons.forgetFailures()
                load(forceRead = true)
            }
        }
        restoreSavedState()
        load(keepStatus = lastStatus != null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SELECTED, selected)
    }

    override fun onDestroyView() {
        flow.destroy()
        super.onDestroyView()
    }

    private fun load(keepStatus: Boolean = false, forceRead: Boolean = false) {
        if (loading) return
        val app = requireContext().applicationContext
        val saved = if (forceRead) null else AdviceSnapshotLoader.restore(app)
        if (saved != null) {
            showSnapshot(keepStatus)
            return
        }
        if (!api.discover().found) {
            host.status(getString(R.string.character_stats_no_aquilum))
            return
        }
        if (!api.hasAccessPermission()) {
            host.status(getString(R.string.permission_why))
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        loading = true
        reload.isEnabled = false
        if (!keepStatus) host.status(getString(R.string.inventory_loading))
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val snap = if (forceRead) AdviceSnapshotLoader.reload(app, api) else AdviceSnapshotLoader.current(app, api)
                    InventorySnapshotFactory.fromAdvice(snap)
                }
            }
            loading = false
            reload.isEnabled = !flow.busy
            result.onSuccess { snap ->
                snapshot = snap
                if (!keepStatus) host.status("")
                bindTabs(snap)
            }.onFailure { host.status(it.message ?: it.toString()) }
        }
    }

    private fun showSnapshot(keepStatus: Boolean) {
        val saved = AdviceSnapshotLoader.restore(requireContext()) ?: return
        val snap = InventorySnapshotFactory.fromAdvice(saved)
        snapshot = snap
        if (!keepStatus) host.status("")
        bindTabs(snap)
    }

    private fun bindTabs(snap: InventorySnapshot) {
        val owners = snap.owners
        val wanted = owners.firstOrNull { it.path == selected }
            ?: owners.firstOrNull {
                !it.stash && LigmarClassMatcher.normalizeClassToken(it.name) ==
                    AdvisorSettings.selectedCharacter(requireContext()).displayName
            }
            ?: owners.firstOrNull()
        selected = wanted?.path
        tabs.removeAllTabs()
        for (o in owners) tabs.addTab(tabs.newTab().setText(o.name).setTag(o.path), o === wanted)
        render()
    }

    private fun render() {
        renderGeneration++
        items.removeAllViews()
        val snap = snapshot ?: return
        val owner = snap.owners.firstOrNull { it.path == selected } ?: return
        items.addView(label(owner.path))
        if (owner.problem == null) items.addView(label(getString(R.string.inventory_hint)))
        owner.problem?.let {
            items.addView(label("${getString(R.string.inventory_unsupported)} $it"))
            return
        }
        if (owner.stash) {
            section(snap, owner, "Содержимое (${owner.entries.size})", owner.entries)
        } else {
            items.addView(label("Вместимость: ${owner.used}/${InventoryFormat.CAPACITY}", bold = true))
            section(snap, owner, "Надетое", owner.entries.filter { it.ref.place == Place.EQUIPPED })
            section(snap, owner, "Рюкзак", owner.entries.filter { it.ref.place == Place.BACKPACK })
        }
    }

    private fun section(snap: InventorySnapshot, owner: InventoryOwner, title: String, entries: List<InventoryEntry>) {
        items.addView(label(title, bold = true).apply { setPadding(0, dp(12), 0, dp(4)) })
        if (entries.isEmpty()) items.addView(label("Пусто"))
        val generation = renderGeneration
        for (e in entries) {
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setBackgroundColor(0x12000000)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(4) }
            }
            val icon = ImageView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(52)).apply { marginEnd = dp(8) }
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = getString(R.string.inventory_icon_cd)
                visibility = View.GONE
            }
            val text = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val head = if (e.slotLabel.isEmpty()) e.cells.label else "${e.slotLabel}: ${e.cells.label}"
            text.addView(label(head, bold = true))
            val params = InventoryFormat.plain(e.cells.params)
            if (params.isNotEmpty()) text.addView(label(params))
            val req = InventoryFormat.plain(e.cells.requirements)
            if (req.isNotEmpty()) text.addView(label("Требования: $req"))
            row.addView(icon)
            row.addView(text)
            if (e.movable) {
                row.isClickable = true
                row.isFocusable = true
                row.setOnClickListener { if (!loading) flow.manual(snap, owner, e, host) }
            } else {
                row.alpha = 0.5f
            }
            items.addView(row)
            val path = InventoryImageLink.path(e.cells.image)
            if (path != null) bindIcon(icon, path, generation)
        }
    }

    private fun bindIcon(icon: ImageView, path: String, generation: Int) {
        viewLifecycleOwner.lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { icons.bitmap(path) } ?: return@launch
            if (!isAdded || view == null || generation != renderGeneration) return@launch
            icon.setImageBitmap(bitmap)
            icon.visibility = View.VISIBLE
        }
    }

    private fun label(text: String, bold: Boolean = false) = TextView(requireContext()).apply {
        this.text = text
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val KEY_SELECTED = "selected_owner"
    }
}
