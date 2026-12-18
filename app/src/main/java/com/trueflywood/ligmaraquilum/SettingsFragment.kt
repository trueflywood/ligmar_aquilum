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
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceProfiles
import com.trueflywood.ligmaraquilum.ligmar.advice.ProfileSelection
import kotlinx.coroutines.withContext
import org.json.JSONObject

class SettingsFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var workspaceSpinner: Spinner
    private lateinit var stashSpinner: Spinner
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var characterNotes: LinearLayout
    private lateinit var adviceProfiles: LinearLayout

    private data class CharacterRow(
        val role: CharacterRole,
        val spinner: Spinner,
        var options: List<String> = emptyList(),
        var suppress: Boolean = false,
    )

    private data class ProfileOption(
        val label: String,
        val selection: ProfileSelection,
    )

    private data class ProfileRow(
        val role: CharacterRole,
        val spinner: Spinner,
        val options: List<ProfileOption>,
        var suppress: Boolean = false,
    )

    private val characterRows = mutableListOf<CharacterRow>()
    private val profileRows = mutableListOf<ProfileRow>()
    private var stashOptions: List<String> = emptyList()
    private var suppressStashCallback = false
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
            loadNoteOptions()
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
        stashSpinner = view.findViewById(R.id.stashSpinner)
        status = view.findViewById(R.id.settingsStatus)
        output = view.findViewById(R.id.settingsOutput)
        characterNotes = view.findViewById(R.id.characterNotes)
        adviceProfiles = view.findViewById(R.id.adviceProfiles)

        val syncBefore = view.findViewById<CheckBox>(R.id.syncBefore)
        syncBefore.isChecked = AdvisorSettings.syncBeforeAdvice(requireContext())
        syncBefore.setOnCheckedChangeListener { _, checked ->
            AdvisorSettings.setSyncBeforeAdvice(requireContext(), checked)
        }

        stashSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (suppressStashCallback) return
                val path = if (position <= 0) null else stashOptions.getOrNull(position - 1)
                AdvisorSettings.setStashNotePath(requireContext(), path)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        bindPathSpinner(
            spinner = stashSpinner,
            savedPath = AdvisorSettings.stashNotePath(requireContext()),
            paths = emptyList(),
            onBound = { options -> stashOptions = options },
            setSuppress = { suppressStashCallback = it },
        )

        buildAdviceProfileRows()
        buildCharacterRows()

        workspaceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (suppressWorkspaceCallback) return
                val address = if (position <= 0) null else workspaces.getOrNull(position - 1)?.address
                AdvisorSettings.setWorkspace(requireContext(), address)
                refreshStatus()
                loadNoteOptions()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        view.findViewById<Button>(R.id.refreshWorkspaces).setOnClickListener {
            ensureReadyThen {
                loadWorkspaces(showOutput = true)
                loadNoteOptions()
            }
        }
        view.findViewById<Button>(R.id.refreshCharacterNotes).setOnClickListener {
            ensureReadyThen { loadNoteOptions(showOutput = true) }
        }

        bindWorkspaceSpinner(emptyList())
        output.text = getString(R.string.settings_load_hint)
        ensureReadyThen {
            refreshStatus()
            loadWorkspaces(showOutput = false)
            loadNoteOptions()
        }
    }
    private fun buildAdviceProfileRows() {
        profileRows.clear()
        adviceProfiles.removeAllViews()
        val density = resources.displayMetrics
        val labelPadTop = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, density).toInt()
        for (role in CharacterRole.entries) {
            val options = profileOptionsFor(role)
            val label = TextView(requireContext()).apply {
                text = role.displayName
                setPadding(0, labelPadTop, 0, 0)
            }
            val spinner = Spinner(requireContext())
            val row = ProfileRow(role = role, spinner = spinner, options = options)
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                    if (row.suppress) return
                    val opt = row.options.getOrNull(position) ?: return
                    AdvisorSettings.setAdviceProfileSelection(requireContext(), role, opt.selection)
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
            val labels = options.map { it.label }
            row.suppress = true
            spinner.adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_dropdown_item,
                labels,
            )
            val saved = AdvisorSettings.adviceProfileSelection(requireContext(), role)
            val index = options.indexOfFirst { optionMatches(it.selection, saved) }
                .coerceAtLeast(0)
            spinner.setSelection(index.coerceIn(0, labels.lastIndex))
            row.suppress = false
            adviceProfiles.addView(label)
            adviceProfiles.addView(spinner)
            profileRows += row
        }
    }

    private fun profileOptionsFor(role: CharacterRole): List<ProfileOption> {
        val klass = role.displayName
        val profiles = AdviceProfiles.forClass(klass)
        return when (role) {
            CharacterRole.WARRIOR, CharacterRole.ASSASSIN -> {
                val auto = ProfileOption(
                    label = getString(R.string.advice_profile_auto_weapon),
                    selection = ProfileSelection(autoFromWeapon = true, profileId = null),
                )
                val fixed = profiles.map { p ->
                    ProfileOption(
                        label = p.id.displayName,
                        selection = ProfileSelection(autoFromWeapon = false, profileId = p.id),
                    )
                }
                listOf(auto) + fixed
            }
            CharacterRole.MAGE, CharacterRole.PRIEST -> profiles.map { p ->
                ProfileOption(
                    label = "${role.displayName} · ${p.shortLabel}",
                    selection = ProfileSelection(autoFromWeapon = false, profileId = p.id),
                )
            }
            CharacterRole.ARCHER, CharacterRole.GUARDIAN -> {
                val only = profiles.firstOrNull()
                listOf(
                    ProfileOption(
                        label = only?.id?.displayName
                            ?: getString(R.string.advice_profile_fixed_single),
                        selection = ProfileSelection(
                            autoFromWeapon = false,
                            profileId = only?.id,
                        ),
                    ),
                )
            }
        }
    }

    private fun optionMatches(option: ProfileSelection, saved: ProfileSelection): Boolean {
        if (option.autoFromWeapon != saved.autoFromWeapon) return false
        if (option.autoFromWeapon) return true
        return option.profileId == saved.profileId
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

    private fun loadNoteOptions(showOutput: Boolean = false) {
        if (showOutput) {
            output.text = "Поиск заметок (тайник и персонажи)…"
        }
        viewLifecycleOwner.lifecycleScope.launch {
            data class RoleSearch(
                val role: CharacterRole,
                val roleOk: Boolean,
                val roleError: String?,
                val paths: List<String>,
            )
            data class SearchBatch(
                val stashOk: Boolean,
                val stashError: String?,
                val stashPaths: List<String>,
                val personazhOk: Boolean,
                val personazhError: String?,
                val personazhPaths: List<String>,
                val roles: List<RoleSearch>,
            )
            val batch = withContext(Dispatchers.IO) {
                coroutineScope {
                    val stashDeferred = async {
                        val response = api.searchNotes(AdvisorSettings.STASH_SEARCH_QUERY)
                        Triple(
                            response.ok,
                            response.error,
                            if (response.ok) api.parseSearchNotePaths(response) else emptyList(),
                        )
                    }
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
                    val (stashOk, stashError, stashPaths) = stashDeferred.await()
                    val (personazhOk, personazhError, personazhPaths) = personazhDeferred.await()
                    val roles = roleDeferred.awaitAll().map { (role, response, rolePaths) ->
                        // Сначала роль, потом «персонаж»; дубли из «персонаж» отбрасываем.
                        val merged = LinkedHashSet<String>().apply {
                            addAll(rolePaths)
                            addAll(personazhPaths)
                        }.toList()
                        RoleSearch(role, response.ok, response.error, merged)
                    }
                    SearchBatch(
                        stashOk, stashError, stashPaths,
                        personazhOk, personazhError, personazhPaths,
                        roles,
                    )
                }
            }
            if (!isAdded) return@launch
            val summary = StringBuilder()
            var anyError = !batch.stashOk || !batch.personazhOk
            if (!batch.stashOk) {
                summary.appendLine(
                    "«${AdvisorSettings.STASH_SEARCH_QUERY}»: ошибка — ${batch.stashError ?: "search_notes"}",
                )
            } else {
                summary.appendLine(
                    "«${AdvisorSettings.STASH_SEARCH_QUERY}»: ${batch.stashPaths.size} замет(ок)",
                )
            }
            bindPathSpinner(
                spinner = stashSpinner,
                savedPath = AdvisorSettings.stashNotePath(requireContext()),
                paths = batch.stashPaths,
                onBound = { options -> stashOptions = options },
                setSuppress = { suppressStashCallback = it },
            )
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
                            "(«${item.role.roleSearchQuery}» → «${CharacterRole.PERSONAZH_SEARCH_QUERY}»)",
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
        bindPathSpinner(
            spinner = row.spinner,
            savedPath = AdvisorSettings.characterNotePath(requireContext(), row.role),
            paths = paths,
            onBound = { options -> row.options = options },
            setSuppress = { row.suppress = it },
        )
    }

    private fun bindPathSpinner(
        spinner: Spinner,
        savedPath: String,
        paths: List<String>,
        onBound: (List<String>) -> Unit,
        setSuppress: (Boolean) -> Unit,
    ) {
        val options = paths.toMutableList()
        if (savedPath.isNotBlank() && savedPath !in options) {
            options.add(0, savedPath)
        }
        onBound(options)
        val labels = mutableListOf(getString(R.string.character_note_none))
        labels += options.map { path ->
            path.substringAfterLast('/').ifBlank { path }
        }
        setSuppress(true)
        spinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            labels,
        )
        val index = if (savedPath.isBlank()) {
            0
        } else {
            options.indexOf(savedPath).let { if (it >= 0) it + 1 else 0 }
        }
        spinner.setSelection(index.coerceIn(0, labels.lastIndex))
        setSuppress(false)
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
