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
import android.widget.EditText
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
import com.trueflywood.ligmaraquilum.llm.LlmSettings
import com.trueflywood.ligmaraquilum.llm.OpenAiCompatibleLlmClient
import kotlinx.coroutines.withContext

class SettingsFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var workspaceSpinner: Spinner
    private lateinit var stashSpinner: Spinner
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
            setOutput(null)
            loadWorkspaces()
            loadNoteOptions()
        } else {
            setOutput("Нужен доступ к базе Aquilum.\n\n${getString(R.string.permission_why)}")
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

        bindLlmSettings(view)
        buildAdviceProfileRows()
        buildCharacterRows()

        workspaceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (suppressWorkspaceCallback) return
                val address = if (position <= 0) null else workspaces.getOrNull(position - 1)?.address
                AdvisorSettings.setWorkspace(requireContext(), address)
                loadNoteOptions()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        view.findViewById<Button>(R.id.refreshWorkspaces).setOnClickListener {
            ensureReadyThen {
                loadWorkspaces()
                loadNoteOptions()
            }
        }
        view.findViewById<Button>(R.id.refreshCharacterNotes).setOnClickListener {
            ensureReadyThen { loadNoteOptions() }
        }

        bindWorkspaceSpinner(emptyList())
        setOutput(null)
        ensureReadyThen {
            loadWorkspaces()
            loadNoteOptions()
        }
    }

    private fun bindLlmSettings(view: View) {
        val settings = LlmSettings(requireContext())
        val rulesOnly = view.findViewById<CheckBox>(R.id.llmRulesOnly)
        val apiKey = view.findViewById<EditText>(R.id.llmApiKey)
        val baseUrl = view.findViewById<EditText>(R.id.llmBaseUrl)
        val model = view.findViewById<EditText>(R.id.llmModel)
        val keyState = view.findViewById<TextView>(R.id.llmKeyState)
        val clearKey = view.findViewById<Button>(R.id.llmClearKey)

        fun showKeyState(prefix: Int? = null) {
            val saved = settings.apiKey() != null
            val state = getString(if (saved) R.string.llm_key_saved else R.string.llm_key_missing)
            keyState.text = if (prefix == null) state else "${getString(prefix)}\n$state"
            clearKey.visibility = if (saved) View.VISIBLE else View.GONE
        }

        rulesOnly.isChecked = settings.rulesOnly
        rulesOnly.setOnCheckedChangeListener { _, checked -> settings.rulesOnly = checked }
        baseUrl.setText(settings.baseUrl)
        model.setText(settings.model)
        showKeyState()

        view.findViewById<Button>(R.id.llmSave).setOnClickListener {
            val url = baseUrl.text.toString().trim().ifEmpty { OpenAiCompatibleLlmClient.DEFAULT_BASE_URL }
            if (OpenAiCompatibleLlmClient.endpoint(url) == null) {
                showKeyState(R.string.llm_bad_url)
                return@setOnClickListener
            }
            val key = apiKey.text.toString().trim()
            if (key.isNotEmpty()) {
                val stored = runCatching { settings.setApiKey(key) }.isSuccess
                if (!stored) {
                    showKeyState(R.string.llm_key_save_failed)
                    return@setOnClickListener
                }
                apiKey.text.clear()
            }
            settings.baseUrl = url
            settings.model = model.text.toString()
            baseUrl.setText(settings.baseUrl)
            model.setText(settings.model)
            showKeyState(R.string.llm_saved)
        }
        clearKey.setOnClickListener {
            settings.setApiKey(null)
            apiKey.text.clear()
            showKeyState(R.string.llm_key_cleared)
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

    private fun loadNoteOptions() {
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
            var anyError = !batch.stashOk || !batch.personazhOk
            bindPathSpinner(
                spinner = stashSpinner,
                savedPath = AdvisorSettings.stashNotePath(requireContext()),
                paths = batch.stashPaths,
                onBound = { options -> stashOptions = options },
                setSuppress = { suppressStashCallback = it },
            )
            for (item in batch.roles) {
                val row = characterRows.firstOrNull { it.role == item.role } ?: continue
                if (!item.roleOk) {
                    anyError = true
                }
                // Даже при ошибке одного из поисков показываем то, что удалось собрать.
                bindCharacterSpinner(row, item.paths)
            }
            if (anyError) {
                setOutput("Не удалось загрузить заметки тайника и персонажей. Проверьте доступ к Aquilum.")
            } else {
                setOutput(null)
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

    private fun loadWorkspaces() {
        viewLifecycleOwner.lifecycleScope.launch {
            val response = withContext(Dispatchers.IO) { api.listWorkspaces() }
            if (!isAdded) return@launch
            if (!response.ok) {
                setOutput("Не удалось загрузить базы из Aquilum.")
                return@launch
            }
            workspaces = api.parseWorkspaces(response)
            bindWorkspaceSpinner(workspaces)
            setOutput(null)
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
        if (!discovery.found) {
            setOutput(
                "Aquilum не найден.\n" +
                    "Установите Aquilum и откройте его хотя бы раз.\n" +
                    getString(R.string.permission_why),
            )
            return
        }
        if (!api.hasAccessPermission()) {
            setOutput("${getString(R.string.permission_why)}\n\nЗапрашиваю разрешение…")
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        block()
    }

    private fun setOutput(text: String?) {
        if (!::output.isInitialized) return
        if (text.isNullOrBlank()) {
            output.visibility = View.GONE
            output.text = ""
        } else {
            output.visibility = View.VISIBLE
            output.text = text
        }
    }

    private fun applyBottomInset(root: View) {
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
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
