package com.trueflywood.ligmaraquilum

import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class SettingsFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var workspaceSpinner: Spinner
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var characterNotes: LinearLayout

    private data class CharacterRow(
        val role: CharacterRole,
        val spinner: Spinner,
        var options: List<String> = emptyList(),
        var suppress: Boolean = false,
    )

    private val characterRows = mutableListOf<CharacterRow>()
    private var workspaces: List<AquilumApi.Workspace> = emptyList()
    private var suppressWorkspaceCallback = false

    private val requestAccess = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!isAdded) return@registerForActivityResult
        if (granted) {
            output.text = getString(R.string.permission_why) + "\n\nРазрешение выдано. Загружаю базы…"
            refreshStatus()
            loadWorkspaces(showOutput = true)
            loadCharacterNoteOptions()
        } else {
            output.text = "Разрешение ACCESS_API отклонено.\n\n${getString(R.string.permission_why)}"
            refreshStatus()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyBottomInset(view.findViewById(R.id.settingsRoot))

        api = AquilumApi(requireContext())
        workspaceSpinner = view.findViewById(R.id.workspaceSpinner)
        status = view.findViewById(R.id.settingsStatus)
        output = view.findViewById(R.id.settingsOutput)
        characterNotes = view.findViewById(R.id.characterNotes)

        val syncBefore = view.findViewById<CheckBox>(R.id.syncBefore)
        syncBefore.isChecked = AdvisorSettings.syncBeforeAdvice(requireContext())
        syncBefore.setOnCheckedChangeListener { _, checked ->
            AdvisorSettings.setSyncBeforeAdvice(requireContext(), checked)
        }

        buildCharacterRows()

        workspaceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (suppressWorkspaceCallback) return
                val address = if (position <= 0) null else workspaces.getOrNull(position - 1)?.address
                AdvisorSettings.setWorkspace(requireContext(), address)
                refreshStatus()
                loadCharacterNoteOptions()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        view.findViewById<Button>(R.id.refreshWorkspaces).setOnClickListener {
            ensureReadyThen {
                loadWorkspaces(showOutput = true)
                loadCharacterNoteOptions()
            }
        }
        view.findViewById<Button>(R.id.refreshCharacterNotes).setOnClickListener {
            ensureReadyThen { loadCharacterNoteOptions(showOutput = true) }
        }

        bindWorkspaceSpinner(emptyList())
        output.text = getString(R.string.settings_load_hint)
        ensureReadyThen {
            refreshStatus()
            loadWorkspaces(showOutput = false)
            loadCharacterNoteOptions()
        }
    }

    private fun buildCharacterRows() {
        characterRows.clear()
        characterNotes.removeAllViews()
        val density = resources.displayMetrics
        val labelPadTop = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, density).toInt()
        for (role in CharacterRole.entries) {
            val label = TextView(requireContext()).apply {
                text = role.displayName
                setPadding(0, labelPadTop, 0, 0)
            }
            val spinner = Spinner(requireContext())
            val row = CharacterRow(role = role, spinner = spinner)
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                    if (row.suppress) return
                    val path = if (position <= 0) null else row.options.getOrNull(position - 1)
                    AdvisorSettings.setCharacterNotePath(requireContext(), role, path)
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
            bindCharacterSpinner(row, emptyList())
            characterNotes.addView(label)
            characterNotes.addView(spinner)
            characterRows += row
        }
    }

    private fun loadCharacterNoteOptions(showOutput: Boolean = false) {
        if (showOutput) {
            output.text = "Поиск заметок персонажей…"
        }
        viewLifecycleOwner.lifecycleScope.launch {
            data class RoleSearch(
                val role: CharacterRole,
                val roleOk: Boolean,
                val roleError: String?,
                val paths: List<String>,
            )
            data class SearchBatch(
                val personazhOk: Boolean,
                val personazhError: String?,
                val personazhPaths: List<String>,
                val roles: List<RoleSearch>,
            )
            val batch = withContext(Dispatchers.IO) {
                coroutineScope {
                    val personazhDeferred = async {
                        val response = api.searchNotes(CharacterRole.PERSONAZH_SEARCH_QUERY)
                        Triple(
                            response.ok,
                            response.error,
                            if (response.ok) api.parseSearchNotePaths(response) else emptyList(),
                        )
                    }
                    val roleDeferred = CharacterRole.entries.map { role ->
                        async {
                            val response = api.searchNotes(role.roleSearchQuery)
                            Triple(role, response, if (response.ok) api.parseSearchNotePaths(response) else emptyList())
                        }
                    }
                    val (personazhOk, personazhError, personazhPaths) = personazhDeferred.await()
                    val roles = roleDeferred.awaitAll().map { (role, response, rolePaths) ->
                        // «персонаж» ∪ роль, без дублей; сначала общий поиск, потом уникальные по роли.
                        val merged = LinkedHashSet<String>().apply {
                            addAll(personazhPaths)
                            addAll(rolePaths)
                        }.toList()
                        RoleSearch(role, response.ok, response.error, merged)
                    }
                    SearchBatch(personazhOk, personazhError, personazhPaths, roles)
                }
            }
            if (!isAdded) return@launch
            val summary = StringBuilder()
            var anyError = !batch.personazhOk
            if (!batch.personazhOk) {
                summary.appendLine(
                    "«${CharacterRole.PERSONAZH_SEARCH_QUERY}»: ошибка — ${batch.personazhError ?: "search_notes"}",
                )
            } else {
                summary.appendLine(
                    "«${CharacterRole.PERSONAZH_SEARCH_QUERY}»: ${batch.personazhPaths.size} замет(ок)",
                )
            }
            for (item in batch.roles) {
                val row = characterRows.firstOrNull { it.role == item.role } ?: continue
                if (!item.roleOk) {
                    anyError = true
                    summary.appendLine(
                        "${item.role.displayName}: ошибка роли («${item.role.roleSearchQuery}») — " +
                            (item.roleError ?: "search_notes"),
                    )
                } else {
                    summary.appendLine(
                        "${item.role.displayName}: ${item.paths.size} уникальн. " +
                            "(«${CharacterRole.PERSONAZH_SEARCH_QUERY}» ∪ «${item.role.roleSearchQuery}»)",
                    )
                }
                // Даже при ошибке одного из поисков показываем то, что удалось собрать.
                bindCharacterSpinner(row, item.paths)
            }
            if (showOutput || anyError) {
                output.text = summary.toString().trimEnd()
            }
        }
    }

    private fun bindCharacterSpinner(row: CharacterRow, paths: List<String>) {
        val saved = AdvisorSettings.characterNotePath(requireContext(), row.role)
        val options = paths.toMutableList()
        if (saved.isNotBlank() && saved !in options) {
            options.add(0, saved)
        }
        row.options = options
        val labels = mutableListOf(getString(R.string.character_note_none))
        labels += options.map { path ->
            path.substringAfterLast('/').ifBlank { path }
        }
        row.suppress = true
        row.spinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            labels,
        )
        val index = if (saved.isBlank()) {
            0
        } else {
            options.indexOf(saved).let { if (it >= 0) it + 1 else 0 }
        }
        row.spinner.setSelection(index.coerceIn(0, labels.lastIndex))
        row.suppress = false
    }

    private fun loadWorkspaces(showOutput: Boolean) {
        if (showOutput) {
            output.text = "Загрузка list_workspaces…"
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val response = withContext(Dispatchers.IO) { api.listWorkspaces() }
            if (!isAdded) return@launch
            if (!response.ok) {
                output.text = format("list_workspaces", response)
                return@launch
            }
            workspaces = api.parseWorkspaces(response)
            bindWorkspaceSpinner(workspaces)
            output.text = buildString {
                appendLine("Баз знаний: ${workspaces.size}")
                workspaces.forEachIndexed { index, ws ->
                    append("${index + 1}. ${ws.address}")
                    if (ws.active) append(" (активная)")
                    append("\n   ${ws.path}")
                    if (index < workspaces.lastIndex) append('\n')
                }
                if (workspaces.size <= 1) {
                    append("\n\nОдна база — выбор не обязателен, используем активную.")
                } else {
                    append("\n\nВыберите нужную базу в списке выше.")
                }
            }
            refreshStatus()
        }
    }

    private fun bindWorkspaceSpinner(items: List<AquilumApi.Workspace>) {
        val labels = mutableListOf(getString(R.string.workspace_default))
        labels += items.map { ws ->
            buildString {
                append(ws.address.ifBlank { ws.path.substringAfterLast('/') })
                if (ws.active) append(" · активная")
            }
        }
        suppressWorkspaceCallback = true
        workspaceSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            labels,
        )
        val saved = AdvisorSettings.workspace(requireContext())
        val index = if (saved.isNullOrBlank()) {
            0
        } else {
            items.indexOfFirst { it.address == saved }.let { if (it >= 0) it + 1 else 0 }
        }
        workspaceSpinner.setSelection(index.coerceIn(0, labels.lastIndex))
        suppressWorkspaceCallback = false
    }

    private fun ensureReadyThen(block: () -> Unit) {
        val discovery = api.discover()
        refreshStatus()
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

    private fun refreshStatus() {
        val discovery = api.discover()
        val ws = AdvisorSettings.workspace(requireContext())
        status.text = buildString {
            append(discovery.detail)
            append(if (api.hasAccessPermission()) " · ACCESS_API=ok" else " · ACCESS_API=нет")
            append(
                if (!ws.isNullOrBlank()) " · выбранная база: $ws"
                else " · база: активная Aquilum",
            )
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
