package com.trueflywood.ligmaraquilum

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Клиент Android External API Aquilum (контракт после правок upstream PR).
 * Discovery — resolveContentProvider(authority), вызовы — ContentProvider.call,
 * ответ — одно поле Bundle "json".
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

    fun hasAccessPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun discover(): Discovery {
        val provider = context.packageManager.resolveContentProvider(
            AUTHORITY,
            PackageManager.GET_META_DATA,
        )
        if (provider == null) {
            return Discovery(
                found = false,
                detail = "Aquilum не найден (нет ContentProvider $AUTHORITY)",
            )
        }
        val version = provider.metaData?.getInt(META_API_VERSION) ?: 0
        return Discovery(
            found = true,
            packageName = provider.packageName,
            apiVersion = version.takeIf { it != 0 },
            detail = "Найден ${provider.packageName}, api_version=${if (version == 0) "?" else version}",
        )
    }

    fun call(method: String, arguments: JSONObject = JSONObject()): Response {
        if (!hasAccessPermission()) {
            return Response(
                ok = false,
                json = "",
                error = "Нет разрешения ACCESS_API — выдайте его в диалоге Android",
            )
        }
        val extras = Bundle().apply {
            putString("arguments", arguments.toString())
        }
        return try {
            val reply = context.contentResolver.call(URI, method, null, extras)
                ?: return Response(ok = false, json = "", error = "ContentProvider вернул null")
            val json = reply.getString("json").orEmpty()
            if (json.isBlank()) {
                return Response(ok = false, json = "", error = "В ответе нет поля json")
            }
            parseJsonResponse(json)
        } catch (error: SecurityException) {
            Response(
                ok = false,
                json = "",
                error = "Нет доступа: ACCESS_API или тумблер «Доступ для приложений» в Aquilum (${error.message})",
            )
        } catch (error: Exception) {
            Response(ok = false, json = "", error = error.message ?: error.toString())
        }
    }

    fun listTools(): Response = call("list_tools")

    fun syncStatus(): Response = call("sync_status")

    fun searchNotes(query: String): Response =
        call("search_notes", JSONObject().put("query", query))

    private fun parseJsonResponse(json: String): Response {
        return try {
            val obj = JSONObject(json)
            Response(
                ok = obj.optBoolean("ok", false),
                json = json,
                result = obj.opt("result")?.toString(),
                error = obj.optString("error").takeIf { it.isNotBlank() },
            )
        } catch (_: Exception) {
            Response(ok = false, json = json, error = "Не удалось разобрать json ответа")
        }
    }

    companion object {
        const val PERMISSION = "com.dmitriy.aquilum.permission.ACCESS_API"
        const val AUTHORITY = "com.dmitriy.aquilum.api"
        const val META_API_VERSION = "com.dmitriy.aquilum.api_version"
        val URI: Uri = Uri.parse("content://$AUTHORITY")
    }
}
