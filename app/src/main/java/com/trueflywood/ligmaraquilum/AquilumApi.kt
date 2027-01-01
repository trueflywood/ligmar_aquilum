package com.trueflywood.ligmaraquilum

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Клиент Android External API Aquilum.
 * Discovery — resolveContentProvider; ответ — Bundle поле `json`.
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
        val apiVersion: Int? = null,
        val json: String,
        val result: Any? = null,
        val error: String? = null,
    )

    data class Workspace(
        val path: String,
        val address: String,
        val active: Boolean,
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

    fun call(
        method: String,
        arguments: JSONObject = JSONObject(),
        workspace: String? = AdvisorSettings.workspace(context),
    ): Response {
        if (!hasAccessPermission()) {
            return Response(
                ok = false,
                json = "",
                error = "Нет разрешения ACCESS_API — выдайте его в диалоге Android",
            )
        }
        val args = JSONObject(arguments.toString())
        if (!workspace.isNullOrBlank() && !args.has("workspace")) {
            args.put("workspace", workspace)
        }
        val extras = Bundle().apply {
            putString("arguments", args.toString())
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

    fun apiInfo(): Response = call("api_info", workspace = null)

    fun listTools(): Response = call("list_tools", workspace = null)

    fun listWorkspaces(): Response = call("list_workspaces", workspace = null)

    fun syncStatus(): Response = call("sync_status")

    fun indexStatus(): Response = call("get_index_status")

    fun syncNow(wait: Boolean = true): Response =
        call("sync_now", JSONObject().put("wait", wait))

    fun searchNotes(query: String): Response =
        call("search_notes", JSONObject().put("query", query))

    fun findNotes(folder: String? = null): Response {
        val args = JSONObject()
        if (!folder.isNullOrBlank()) args.put("folder", folder)
        return call("find_notes", args)
    }

    fun listNotes(
        folder: String? = null,
        query: String? = null,
        offset: Int = 0,
        limit: Int = 100,
    ): Response {
        val args = JSONObject()
            .put("offset", offset)
            .put("limit", limit)
        if (!folder.isNullOrBlank()) args.put("folder", folder)
        if (!query.isNullOrBlank()) args.put("query", query)
        return call("list_notes", args)
    }

    fun readNote(
        note: String,
        heading: String? = null,
        offset: Int? = null,
        limit: Int? = null,
    ): Response {
        val args = JSONObject().put("note", note)
        if (!heading.isNullOrBlank()) args.put("heading", heading)
        if (offset != null) args.put("offset", offset)
        if (limit != null) args.put("limit", limit)
        return call("read_note", args)
    }

    /**
     * Картинка из базы. Байты в JSON не приходят: на Android в ответе `uri`
     * с временным правом чтения для этого приложения.
     */
    fun exportImage(path: String): Response =
        call("export_image", JSONObject().put("path", path))

    fun parseWorkspaces(response: Response): List<Workspace> {
        if (!response.ok) return emptyList()
        val root = response.result as? JSONObject ?: return emptyList()
        val array = root.optJSONArray("workspaces") ?: return emptyList()
        val items = mutableListOf<Workspace>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            items += Workspace(
                path = obj.optString("path"),
                address = obj.optString("address"),
                active = obj.optBoolean("active", false),
            )
        }
        return items
    }

    fun parseNotePaths(response: Response): List<String> {
        if (!response.ok) return emptyList()
        val root = response.result as? JSONObject ?: return emptyList()
        val array = root.optJSONArray("notes") ?: return emptyList()
        return pathsFromJsonArray(array)
    }

    /**
     * Пути заметок из ответа search_notes / list_notes / find_notes.
     * Поддерживает notes / results / hits и строковые элементы.
     */
    fun parseSearchNotePaths(response: Response): List<String> {
        if (!response.ok) return emptyList()
        when (val result = response.result) {
            is JSONObject -> {
                val array = result.optJSONArray("notes")
                    ?: result.optJSONArray("results")
                    ?: result.optJSONArray("hits")
                    ?: return emptyList()
                return pathsFromJsonArray(array).distinct()
            }
            is org.json.JSONArray -> return pathsFromJsonArray(result).distinct()
            else -> return emptyList()
        }
    }

    private fun pathsFromJsonArray(array: org.json.JSONArray): List<String> {
        val paths = mutableListOf<String>()
        for (i in 0 until array.length()) {
            when (val value = array.get(i)) {
                is String -> paths += value
                is JSONObject -> {
                    val path = value.optString("path")
                        .ifBlank { value.optString("note") }
                        .ifBlank { value.optString("file") }
                    if (path.isNotBlank()) paths += path
                }
            }
        }
        return paths.filter { it.isNotBlank() }
    }

    private fun parseJsonResponse(json: String): Response {
        return try {
            val obj = JSONObject(json)
            Response(
                ok = obj.optBoolean("ok", false),
                apiVersion = obj.optInt("apiVersion").takeIf { obj.has("apiVersion") },
                json = json,
                result = obj.opt("result"),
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
        const val LIGMAR_FOLDER = "Ligmar Online"
        const val DEFAULT_CHARACTER_NOTE = "Ligmar Online/Персонажи/Воин.md"
        val URI: Uri = Uri.parse("content://$AUTHORITY")
    }
}
