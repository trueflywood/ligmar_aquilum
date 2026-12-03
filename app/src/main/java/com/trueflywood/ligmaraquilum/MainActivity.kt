package com.trueflywood.ligmaraquilum

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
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
 * Smoke UI + накопление скриншотов через системное «Поделиться» / «Отправить».
 */
class MainActivity : AppCompatActivity() {
    private lateinit var api: AquilumApi
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var query: EditText
    private lateinit var screenshotCount: TextView
    private lateinit var screenshotScroll: View
    private lateinit var screenshotStrip: LinearLayout
    private lateinit var clearShare: Button

    private var screenshots: List<SharedImageStore.Item> = emptyList()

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
        screenshotCount = findViewById(R.id.screenshotCount)
        screenshotScroll = findViewById(R.id.screenshotScroll)
        screenshotStrip = findViewById(R.id.screenshotStrip)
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
        clearShare.setOnClickListener {
            SharedImageStore.clear(this)
            renderScreenshots(emptyList())
            output.text = getString(R.string.screenshots_cleared)
            refreshStatus()
        }

        renderScreenshots(SharedImageStore.list(this))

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
        val uris = SharedImageStore.extractStreamUris(intent)
        if (uris.isEmpty()) {
            output.text = getString(R.string.share_failed)
            return
        }
        output.text = "Сохраняю скриншоты (${uris.size})…"
        lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching { SharedImageStore.importAll(this@MainActivity, uris) }
            }
            imported.onSuccess { items ->
                renderScreenshots(items)
                output.text = "${getString(R.string.share_received)}: +${uris.size}\n" +
                    "Всего в приложении: ${items.size}\n\n" +
                    "Можно снова «Поделиться» — новые добавятся к списку.\n" +
                    "Разбор экранов Ligmar — в следующих фазах."
                refreshStatus()
            }.onFailure { error ->
                output.text = "${getString(R.string.share_failed)}\n${error.message ?: error}"
                renderScreenshots(SharedImageStore.list(this@MainActivity))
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
        val inflater = LayoutInflater.from(this)
        for (item in items) {
            val thumbRoot = inflater.inflate(R.layout.item_screenshot_thumb, screenshotStrip, false)
            val thumb = thumbRoot.findViewById<ImageView>(R.id.thumb)
            val remove = thumbRoot.findViewById<TextView>(R.id.remove)
            thumb.setImageURI(Uri.fromFile(item.file))
            thumb.setOnClickListener {
                output.text = "Скриншот: ${item.displayName}\n${item.file.absolutePath}"
            }
            remove.setOnClickListener {
                val remaining = SharedImageStore.remove(this, item.id)
                renderScreenshots(remaining)
                output.text = getString(R.string.screenshot_removed)
                refreshStatus()
            }
            screenshotStrip.addView(thumbRoot)
        }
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
            if (screenshots.isNotEmpty()) append(" · скринов ${screenshots.size}")
        }
        if (!explain) return
        output.text = if (discovery.found) {
            "Aquilum найден — канал к базе Ligmar.\n" +
                "package=${discovery.packageName}\n" +
                "api_version=${discovery.apiVersion ?: "?"}\n\n" +
                "Скриншоты: ${screenshots.size} (хранятся между запусками).\n" +
                "Добавляйте через «Поделиться» / «Отправить» — по одному или пачкой.\n\n" +
                "1) Aquilum: «Доступ для приложений»\n" +
                "2) ACCESS_API — ${if (api.hasAccessPermission()) "есть" else "нет"}"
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
