package com.trueflywood.ligmaraquilum

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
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
