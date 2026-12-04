package com.trueflywood.ligmaraquilum

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class SettingsFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var workspaceSpinner: Spinner
    private lateinit var status: TextView
    private lateinit var output: TextView
    private val characterNoteFields = mutableListOf<EditText>()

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

        val syncBefore = view.findViewById<CheckBox>(R.id.syncBefore)
        syncBefore.isChecked = AdvisorSettings.syncBeforeAdvice(requireContext())
        syncBefore.setOnCheckedChangeListener { _, checked ->
            AdvisorSettings.setSyncBeforeAdvice(requireContext(), checked)
        }

        bindCharacterNoteFields(view.findViewById(R.id.characterNotes))

        workspaceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (suppressWorkspaceCallback) return
                val address = if (position <= 0) null else workspaces.getOrNull(position - 1)?.address
                AdvisorSettings.setWorkspace(requireContext(), address)
                refreshStatus()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        view.findViewById<Button>(R.id.refreshWorkspaces).setOnClickListener {
            ensureReadyThen { loadWorkspaces(showOutput = true) }
        }

        bindWorkspaceSpinner(emptyList())
        output.text = getString(R.string.settings_load_hint)
        ensureReadyThen {
            refreshStatus()
            loadWorkspaces(showOutput = false)
        }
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

    private fun bindCharacterNoteFields(container: LinearLayout) {
        characterNoteFields.clear()
        container.removeAllViews()
        val density = resources.displayMetrics
        val labelPadTop = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, density).toInt()
        for (slot in 1..AdvisorSettings.CHARACTER_COUNT) {
            val label = TextView(requireContext()).apply {
                text = getString(R.string.character_slot_label, slot)
                setPadding(0, labelPadTop, 0, 0)
            }
            val field = EditText(requireContext()).apply {
                hint = getString(R.string.character_note_hint, slot)
                setSingleLine(false)
                maxLines = 2
                inputType = android.text.InputType.TYPE_CLASS_TEXT
                setText(AdvisorSettings.characterNotePath(requireContext(), slot))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        AdvisorSettings.setCharacterNotePath(
                            requireContext(),
                            slot,
                            s?.toString().orEmpty(),
                        )
                    }
                })
            }
            container.addView(label)
            container.addView(field)
            characterNoteFields += field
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
