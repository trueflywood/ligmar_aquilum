package com.trueflywood.ligmaraquilum

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Smoke UI + приём скриншотов через системное «Поделиться» / «Отправить».
 */
class MainActivity : AppCompatActivity() {
    private lateinit var api: AquilumApi
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var query: EditText
    private lateinit var sharePreviewBox: View
    private lateinit var sharePreview: ImageView
    private lateinit var clearShare: Button

    private var sharedImagePath: String? = null

    private val requestAccess = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            output.text = "Разрешение ACCESS_API выдано.\n" +
                "В Aquilum включите «Доступ для приложений» (раздел MCP / Другие приложения).\n" +
                "После этого можно искать по базе Ligmar."
            refreshStatus()
        } else {
            output.text = "Разрешение ACCESS_API отклонено.\nБез него советы из базы Aquilum недоступны."
            refreshStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarInsets(findViewById(R.id.root))

        api = AquilumApi(this)
        status = findViewById(R.id.status)
        output = findViewById(R.id.output)
        query = findViewById(R.id.query)
        sharePreviewBox = findViewById(R.id.sharePreviewBox)
        sharePreview = findViewById(R.id.sharePreview)
        clearShare = findViewById(R.id.clearShare)

        findViewById<Button>(R.id.check).setOnClickListener { ensureReadyThen { refreshStatus(explain = true) } }
        findViewById<Button>(R.id.listTools).setOnClickListener {
            ensureReadyThen { runCall("list_tools") { api.listTools() } }
        }
        findViewById<Button>(R.id.syncStatus).setOnClickListener {
            ensureReadyThen { runCall("sync_status") { api.syncStatus() } }
        }
        findViewById<Button>(R.id.search).setOnClickListener {
            val text = query.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                output.text = "Введите запрос по Ligmar (механики, юниты, билды…)"
                return@setOnClickListener
            }
            ensureReadyThen { runCall("search_notes") { api.searchNotes(text) } }
        }
        clearShare.setOnClickListener { clearSharedImage() }

        if (isShareIntent(intent)) {
            handleShareIntent(intent)
        } else {
            ensureReadyThen { refreshStatus(explain = true) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isShareIntent(intent)) {
            handleShareIntent(intent)
        }
    }

    private fun isShareIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE
    }

    private fun handleShareIntent(intent: Intent?) {
        val uri = SharedImageStore.extractStreamUri(intent)
        if (uri == null) {
            output.text = getString(R.string.share_failed)
            return
        }
        output.text = "Сохраняю скриншот…"
        lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching { SharedImageStore.importFromShare(this@MainActivity, uri) }
            }
            imported.onSuccess { result ->
                showSharedImage(result.file.toURI().let { Uri.parse(it.toString()) }, result)
            }.onFailure { error ->
                sharePreviewBox.visibility = View.GONE
                clearShare.visibility = View.GONE
                output.text = "${getString(R.string.share_failed)}\n${error.message ?: error}"
            }
        }
    }

    private fun showSharedImage(fileUri: Uri, result: SharedImageStore.Result) {
        sharedImagePath = result.file.absolutePath
        sharePreview.setImageURI(null)
        sharePreview.setImageURI(fileUri)
        sharePreviewBox.visibility = View.VISIBLE
        clearShare.visibility = View.VISIBLE
        output.text = "${getString(R.string.share_received)}\n" +
            "файл: ${result.displayName}\n" +
            "путь: ${result.file.absolutePath}\n\n" +
            "Пока только приём. Разбор экрана Ligmar и совет — в следующих фазах."
        refreshStatus()
    }

    private fun clearSharedImage() {
        sharedImagePath = null
        sharePreview.setImageDrawable(null)
        sharePreviewBox.visibility = View.GONE
        clearShare.visibility = View.GONE
        output.text = "Скриншот убран."
    }

    private fun ensureReadyThen(block: () -> Unit) {
        val discovery = api.discover()
        status.text = discovery.detail
        if (!discovery.found) {
            output.text = "Aquilum не найден.\n" +
                "Установите Aquilum с External API и откройте его хотя бы раз.\n" +
                "Без базы знаний советы по Ligmar Online недоступны."
            return
        }
        if (!api.hasAccessPermission()) {
            output.text = "Нужно разрешение ACCESS_API (dangerous).\nЗапрашиваю диалог Android…"
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        block()
    }

    private fun refreshStatus(explain: Boolean = false) {
        val discovery = api.discover()
        status.text = buildString {
            append(discovery.detail)
            append(if (api.hasAccessPermission()) " · ACCESS_API=ok" else " · ACCESS_API=нет")
            if (sharedImagePath != null) append(" · скриншот")
        }
        if (!explain) return
        output.text = if (discovery.found) {
            "Aquilum найден — канал к базе Ligmar.\n" +
                "package=${discovery.packageName}\n" +
                "api_version=${discovery.apiVersion ?: "?"}\n\n" +
                "1) В Aquilum: «Доступ для приложений» — включить\n" +
                "2) Здесь: ACCESS_API — ${if (api.hasAccessPermission()) "есть" else "нет"}\n\n" +
                "Скриншот: «Поделиться» / «Отправить» → Ligmar Advisor.\n" +
                "Пока проверка канала: list_tools / поиск / sync_status."
        } else {
            "Aquilum не найден.\nУстановите Aquilum с External API и откройте его хотя бы раз."
        }
    }

    private fun runCall(title: String, block: () -> AquilumApi.Response) {
        output.text = "Вызов $title…"
        lifecycleScope.launch {
            val response = withContext(Dispatchers.IO) { block() }
            output.text = format(title, response)
        }
    }

    private fun format(title: String, response: AquilumApi.Response): String {
        val body = when {
            response.json.isNotBlank() -> pretty(response.json)
            !response.error.isNullOrBlank() -> response.error
            else -> "(пустой ответ)"
        }
        return "$title → ok=${response.ok}\n\n$body"
    }

    private fun pretty(raw: String): String = try {
        JSONObject(raw).toString(2)
    } catch (_: Exception) {
        raw
    }

    private fun applySystemBarInsets(root: View) {
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars: Insets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
