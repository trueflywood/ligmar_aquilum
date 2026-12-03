package com.trueflywood.ligmaraquilum

import org.json.JSONArray
import org.json.JSONObject

/** Достаёт человекочитаемый текст из ответа Aquilum, не сырой JSON целиком. */
object NoteDisplay {
    fun formatRead(response: AquilumApi.Response): String {
        if (!response.ok) {
            return response.error ?: "Ошибка чтения"
        }
        val result = response.result
        return when (result) {
            is JSONObject -> formatNoteObject(result)
            is JSONArray -> {
                buildString {
                    for (i in 0 until result.length()) {
                        val item = result.opt(i)
                        if (i > 0) append("\n\n———\n\n")
                        append(
                            when (item) {
                                is JSONObject -> formatNoteObject(item)
                                else -> item?.toString().orEmpty()
                            },
                        )
                    }
                }
            }
            is String -> result
            null -> "(пусто)"
            else -> result.toString()
        }
    }

    fun formatNoteList(paths: List<String>, totalHint: String? = null): String {
        if (paths.isEmpty()) return "Заметок не найдено"
        return buildString {
            if (!totalHint.isNullOrBlank()) appendLine(totalHint)
            paths.forEachIndexed { index, path ->
                append("${index + 1}. $path")
                if (index < paths.lastIndex) append('\n')
            }
        }
    }

    private fun formatNoteObject(obj: JSONObject): String {
        // batch read_note: { notes: [ ... ] }
        obj.optJSONArray("notes")?.let { array ->
            return formatRead(
                AquilumApi.Response(ok = true, json = "", result = array),
            )
        }
        if (obj.has("error") && !obj.has("content")) {
            return "Ошибка: ${obj.optString("error")}"
        }
        val path = obj.optString("path").ifBlank { obj.optString("note") }
        val heading = obj.optString("heading").takeIf { it.isNotBlank() && it != "null" }
        val content = obj.optString("content")
        val truncated = obj.optBoolean("truncated", false)
        val nextOffset = if (obj.has("nextOffset") && !obj.isNull("nextOffset")) {
            obj.opt("nextOffset")?.toString()
        } else {
            null
        }
        return buildString {
            if (path.isNotBlank()) appendLine("Заметка: $path")
            if (!heading.isNullOrBlank()) appendLine("Раздел: $heading")
            if (isNotEmpty()) appendLine()
            append(content.ifBlank { "(нет текста content)" })
            if (truncated) {
                append("\n\n…обрезано")
                if (!nextOffset.isNullOrBlank()) append(" (nextOffset=$nextOffset)")
            }
        }
    }
}
