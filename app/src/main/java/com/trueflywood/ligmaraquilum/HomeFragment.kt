package com.trueflywood.ligmaraquilum

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class HomeFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var output: TextView
    private lateinit var query: EditText
    private lateinit var notePath: EditText
    private lateinit var heading: EditText
    private lateinit var characterSpinner: Spinner
    private lateinit var screenshotCount: TextView
    private lateinit var screenshotScroll: View
    private lateinit var screenshotStrip: LinearLayout
    private lateinit var clearShare: Button

    private var screenshots: List<SharedImageStore.Item> = emptyList()
    private var pendingShareIntent: Intent? = null
    private var suppressCharacterCallback = false

    private val requestAccess = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!isAdded) return@registerForActivityResult
        if (granted) {
            output.text = getString(R.string.permission_why) + "\n\nРазрешение выдано."
            refreshStatus(explain = true)
        } else {
            output.text = "Разрешение ACCESS_API отклонено.\n\n${getString(R.string.permission_why)}"
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyBottomInset(view.findViewById(R.id.homeRoot))

        api = AquilumApi(requireContext())
        output = view.findViewById(R.id.output)
        query = view.findViewById(R.id.query)
        notePath = view.findViewById(R.id.notePath)
        heading = view.findViewById(R.id.heading)
        characterSpinner = view.findViewById(R.id.characterSpinner)
        screenshotCount = view.findViewById(R.id.screenshotCount)
        screenshotScroll = view.findViewById(R.id.screenshotScroll)
        screenshotStrip = view.findViewById(R.id.screenshotStrip)
        clearShare = view.findViewById(R.id.clearShare)

        bindCharacterSpinner()

        view.findViewById<Button>(R.id.check).setOnClickListener {
            ensureReadyThen { refreshStatus(explain = true) }
        }
        view.findViewById<Button>(R.id.listLigmar).setOnClickListener {
            ensureReadyThen { listLigmarNotes() }
        }
        view.findViewById<Button>(R.id.readNote).setOnClickListener {
            ensureReadyThen { readSelectedNote() }
        }
        view.findViewById<Button>(R.id.syncNow).setOnClickListener {
            ensureReadyThen { runCall("sync_now") { api.syncNow(wait = true) } }
        }
        view.findViewById<Button>(R.id.listTools).setOnClickListener {
            ensureReadyThen { runCall("list_tools") { api.listTools() } }
        }
        view.findViewById<Button>(R.id.syncStatus).setOnClickListener {
            ensureReadyThen { runCall("sync_status") { api.syncStatus() } }
        }
        view.findViewById<Button>(R.id.search).setOnClickListener {
            val text = query.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                output.text = "Введите запрос для search_notes"
                return@setOnClickListener
            }
            ensureReadyThen { runCall("search_notes") { api.searchNotes(text) } }
        }
        clearShare.setOnClickListener {
            SharedImageStore.clear(requireContext())
            renderScreenshots(emptyList())
            output.text = getString(R.string.screenshots_cleared)
        }

        renderScreenshots(SharedImageStore.list(requireContext()))

        val share = pendingShareIntent
        pendingShareIntent = null
        if (share != null && isShareIntent(share)) {
            handleShareIntent(share)
        } else {
            ensureReadyThen { refreshStatus(explain = true) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::characterSpinner.isInitialized) return
        applyCharacterNote(AdvisorSettings.selectedCharacter(requireContext()))
    }

    fun receiveShareIntent(intent: Intent) {
        if (!isAdded || view == null) {
            pendingShareIntent = intent
            return
        }
        handleShareIntent(intent)
    }

    private fun isShareIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE
    }

    private fun handleShareIntent(intent: Intent?) {
        val uris = SharedImageStore.extractStreamUris(intent)
        if (uris.isEmpty()) {
            output.text = getString(R.string.share_failed)
            return
        }
        output.text = "Сохраняю скриншоты (${uris.size})…"
        viewLifecycleOwner.lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching { SharedImageStore.importAll(requireContext(), uris) }
            }
            if (!isAdded) return@launch
            imported.onSuccess { items ->
                renderScreenshots(items)
                output.text = "${getString(R.string.share_received)}: +${uris.size}\n" +
                    "Всего в приложении: ${items.size}"
            }.onFailure { error ->
                output.text = "${getString(R.string.share_failed)}\n${error.message ?: error}"
                renderScreenshots(SharedImageStore.list(requireContext()))
            }
        }
    }

    private fun renderScreenshots(items: List<SharedImageStore.Item>) {
        screenshots = items
        screenshotStrip.removeAllViews()
        if (items.isEmpty()) {
            screenshotCount.text = getString(R.string.screenshots_empty)
            screenshotScroll.visibility = View.GONE
            clearShare.visibility = View.GONE
            return
        }
        screenshotCount.text = getString(R.string.screenshots_count, items.size)
        screenshotScroll.visibility = View.VISIBLE
        clearShare.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(requireContext())
        for (item in items) {
            val thumbRoot = inflater.inflate(R.layout.item_screenshot_thumb, screenshotStrip, false)
            val thumb = thumbRoot.findViewById<ImageView>(R.id.thumb)
            val remove = thumbRoot.findViewById<TextView>(R.id.remove)
            thumb.setImageURI(Uri.fromFile(item.file))
            thumb.setOnClickListener {
                output.text = "Скриншот: ${item.displayName}\n${item.file.absolutePath}"
            }
            remove.setOnClickListener {
                val remaining = SharedImageStore.remove(requireContext(), item.id)
                renderScreenshots(remaining)
                output.text = getString(R.string.screenshot_removed)
            }
            screenshotStrip.addView(thumbRoot)
        }
    }

    private fun listLigmarNotes() {
        output.text = "list_notes «${AquilumApi.LIGMAR_FOLDER}»…"
        viewLifecycleOwner.lifecycleScope.launch {
            maybeSyncBefore()
            val response = withContext(Dispatchers.IO) {
                api.listNotes(folder = AquilumApi.LIGMAR_FOLDER, limit = 200)
            }
            if (!isAdded) return@launch
            if (!response.ok) {
                output.text = format("list_notes", response)
                return@launch
            }
            val paths = api.parseNotePaths(response)
            val total = (response.result as? JSONObject)?.optInt("total", paths.size) ?: paths.size
            output.text = NoteDisplay.formatNoteList(paths, "Папка «${AquilumApi.LIGMAR_FOLDER}»: $total")
            paths.firstOrNull { it.contains("Персонажи") && it.endsWith(".md") }?.let { sample ->
                notePath.setText(sample)
                persistCurrentNotePath(sample)
            }
        }
    }

    private fun readSelectedNote() {
        val path = notePath.text?.toString()?.trim().orEmpty()
        if (path.isEmpty()) {
            output.text = "Укажите путь заметки"
            return
        }
        persistCurrentNotePath(path)
        val section = heading.text?.toString()?.trim().orEmpty().ifBlank { null }
        output.text = "Читаю $path…"
        viewLifecycleOwner.lifecycleScope.launch {
            maybeSyncBefore()
            val response = withContext(Dispatchers.IO) {
                api.readNote(note = path, heading = section)
            }
            if (!isAdded) return@launch
            output.text = if (response.ok) {
                NoteDisplay.formatRead(response)
            } else {
                format("read_note", response)
            }
        }
    }

    private suspend fun maybeSyncBefore() {
        if (!AdvisorSettings.syncBeforeAdvice(requireContext())) return
        withContext(Dispatchers.IO) { api.syncNow(wait = true) }
    }

    private fun bindCharacterSpinner() {
        val labels = (1..AdvisorSettings.CHARACTER_COUNT).map { slot ->
            getString(R.string.character_picker_item, slot)
        }
        characterSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            labels,
        )
        characterSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (suppressCharacterCallback) return
                val slot = position + 1
                AdvisorSettings.setSelectedCharacter(requireContext(), slot)
                applyCharacterNote(slot)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        val selected = AdvisorSettings.selectedCharacter(requireContext())
        suppressCharacterCallback = true
        characterSpinner.setSelection(selected - 1)
        suppressCharacterCallback = false
        applyCharacterNote(selected)
    }

    private fun applyCharacterNote(slot: Int) {
        val path = AdvisorSettings.characterNotePath(requireContext(), slot)
        notePath.setText(path)
        if (path.isNotBlank()) {
            AdvisorSettings.setNotePath(requireContext(), path)
        }
    }

    private fun persistCurrentNotePath(path: String) {
        AdvisorSettings.setNotePath(requireContext(), path)
        val slot = AdvisorSettings.selectedCharacter(requireContext())
        AdvisorSettings.setCharacterNotePath(requireContext(), slot, path)
    }

    private fun ensureReadyThen(block: () -> Unit) {
        val discovery = api.discover()
        if (!discovery.found) {
            output.text = "Aquilum не найден.\n" +
                "Установите сборку с External API и откройте её хотя бы раз.\n" +
                getString(R.string.permission_why)
            return
        }
        if (!api.hasAccessPermission()) {
            output.text = "${getString(R.string.permission_why)}\n\nЗапрашиваю диалог Android…"
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        block()
    }

    private fun refreshStatus(explain: Boolean = false) {
        if (!explain) return
        val discovery = api.discover()
        output.text = if (discovery.found) {
            "Aquilum найден.\n" +
                "package=${discovery.packageName}\n" +
                "api_version=${discovery.apiVersion ?: "?"}\n\n" +
                "${getString(R.string.permission_why)}\n\n" +
                "База, синхронизация и пути персонажей — в Настройках.\n" +
                "На Главной выберите персонажа — подставится его заметка.\n" +
                "Дальше: «Список Ligmar» → «Читать заметку»."
        } else {
            "Aquilum не найден.\nУстановите сборку с External API."
        }
    }

    private fun runCall(title: String, block: () -> AquilumApi.Response) {
        output.text = "Вызов $title…"
        viewLifecycleOwner.lifecycleScope.launch {
            val response = withContext(Dispatchers.IO) { block() }
            if (!isAdded) return@launch
            output.text = format(title, response)
        }
    }

    private fun format(title: String, response: AquilumApi.Response): String {
        val body = when {
            !response.error.isNullOrBlank() && !response.ok -> response.error
            response.json.isNotBlank() -> pretty(response.json)
            else -> "(пустой ответ)"
        }
        return "$title → ok=${response.ok}\n\n$body"
    }

    private fun pretty(raw: String): String = try {
        JSONObject(raw).toString(2)
    } catch (_: Exception) {
        raw
    }

    private fun applyBottomInset(root: View) {
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseLeft + bars.left,
                baseTop,
                baseRight + bars.right,
                baseBottom + bars.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
