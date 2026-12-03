package com.trueflywood.ligmaraquilum

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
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
 * Первый срез: проверка связи с Aquilum.
 * Дальше сюда придёт запрос совета по Ligmar Online + нейросеть поверх базы.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var api: AquilumApi
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var query: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarInsets(findViewById(R.id.root))

        api = AquilumApi(this)
        status = findViewById(R.id.status)
        output = findViewById(R.id.output)
        query = findViewById(R.id.query)

        findViewById<Button>(R.id.check).setOnClickListener { checkAquilum() }
        findViewById<Button>(R.id.listTools).setOnClickListener { runCall("list_tools") { api.listTools() } }
        findViewById<Button>(R.id.syncStatus).setOnClickListener { runCall("sync_status") { api.syncStatus() } }
        findViewById<Button>(R.id.search).setOnClickListener {
            val text = query.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                output.text = "Введите запрос по Ligmar (механики, юниты, билды…)"
                return@setOnClickListener
            }
            runCall("search_notes") { api.searchNotes(text) }
        }

        checkAquilum()
    }

    private fun checkAquilum() {
        val discovery = api.discover()
        status.text = discovery.detail
        output.text = if (discovery.found) {
            "Aquilum найден — база Ligmar доступна по IPC.\n" +
                "package=${discovery.packageName}\n" +
                "api_version=${discovery.apiVersion ?: "?"}\n\n" +
                "Пока это проверка канала: list_tools / search_notes / sync_status.\n" +
                "Советы нейросети появятся в следующих сборках."
        } else {
            "Aquilum не найден.\n" +
                "Установите Aquilum 0.3.39+ с External API и откройте его хотя бы раз.\n" +
                "Без базы знаний советы по Ligmar Online недоступны."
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
        val value = JSONObject(raw)
        value.toString(2)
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
