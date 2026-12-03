package com.trueflywood.ligmaraquilum

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject

/**
 * Клиент Android External API Aquilum.
 * Discovery — по action, вызовы — через ContentProvider.call.
 *
 * База знаний Ligmar Online живёт в Aquilum; это приложение читает её
 * через IPC и позже подключит нейросеть для советов в игре.
 */
class AquilumApi(private val context: Context) {
    data class Discovery(
        val found: Boolean,
        val packageName: String? = null,
        val apiVersion: Int? = null,
        val detail: String = "",
    )

    data class Response(
        val ok: Boolean,
        val json: String,
        val result: String? = null,
        val error: String? = null,
    )

    fun discover(): Discovery {
        val intent = Intent(ACTION)
        val services = context.packageManager.queryIntentServices(intent, PackageManager.GET_META_DATA)
        if (services.isEmpty()) {
            return Discovery(found = false, detail = "Aquilum не найден (нет службы EXTERNAL_API)")
        }
        val info = services.first().serviceInfo
        val version = info.metaData?.getInt(META_API_VERSION)
            ?: info.applicationInfo.metaData?.getInt(META_API_VERSION)
        return Discovery(
            found = true,
            packageName = info.packageName,
            apiVersion = if (version == 0) null else version,
            detail = "Найден ${info.packageName}, api_version=${version ?: "?"}",
        )
    }

    fun call(method: String, arguments: JSONObject = JSONObject()): Response {
        val extras = Bundle().apply {
            putString("arguments", arguments.toString())
        }
        return try {
            val reply = context.contentResolver.call(URI, method, null, extras)
                ?: return Response(ok = false, json = "", error = "ContentProvider вернул null")
            val json = reply.getString("json").orEmpty()
            Response(
                ok = reply.getBoolean("ok", false),
                json = json.ifEmpty { prettyFallback(reply) },
                result = reply.getString("result"),
                error = reply.getString("error"),
            )
        } catch (error: SecurityException) {
            Response(
                ok = false,
                json = "",
                error = "Нет доступа: проверьте permission ACCESS_API (${error.message})",
            )
        } catch (error: Exception) {
            Response(ok = false, json = "", error = error.message ?: error.toString())
        }
    }

    fun listTools(): Response = call("list_tools")

    fun syncStatus(): Response = call("sync_status")

    fun searchNotes(query: String): Response =
        call("search_notes", JSONObject().put("query", query))

    private fun prettyFallback(reply: Bundle): String {
        val map = mutableMapOf<String, Any?>()
        for (key in reply.keySet()) {
            map[key] = reply.get(key)
        }
        return map.toString()
    }

    companion object {
        const val ACTION = "com.dmitriy.aquilum.action.EXTERNAL_API"
        const val AUTHORITY = "com.dmitriy.aquilum.api"
        const val META_API_VERSION = "com.dmitriy.aquilum.api_version"
        val URI: Uri = Uri.parse("content://$AUTHORITY/v1")
    }
}
