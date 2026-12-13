package com.trueflywood.ligmaraquilum

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Накопление скриншотов из Share / «Отправить» / выбора из галереи.
 * Файлы живут в filesDir (не в cache), индекс — SharedPreferences.
 */
object SharedImageStore {
    private const val PREFS = "shared_screenshots"
    private const val KEY_ITEMS = "items"
    private const val DIR = "shared_screenshots"
    private const val MAX_ITEMS = 30

    data class Item(
        val id: String,
        val file: File,
        val displayName: String,
        val addedAtMs: Long,
        val sourceKey: String = "",
    )

    fun extractStreamUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(streamExtra(intent))
            Intent.ACTION_SEND_MULTIPLE -> streamListExtra(intent).orEmpty()
            else -> emptyList()
        }
    }

    fun list(context: Context): List<Item> {
        val dir = storageDir(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        val items = mutableListOf<Item>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            val name = obj.optString("displayName", "screenshot.png")
            val added = obj.optLong("addedAtMs", 0L)
            val fileName = obj.optString("fileName")
            val sourceKey = obj.optString("sourceKey", "")
            if (id.isBlank() || fileName.isBlank()) continue
            val file = File(dir, fileName)
            if (!file.isFile) continue
            items += Item(
                id = id,
                file = file,
                displayName = name,
                addedAtMs = added,
                sourceKey = sourceKey,
            )
        }
        // Новые сверху
        return items.sortedByDescending { it.addedAtMs }
    }

    fun importAll(context: Context, uris: List<Uri>): List<Item> {
        if (uris.isEmpty()) return list(context)
        val existing = list(context).toMutableList()
        val knownSources = existing.map { it.sourceKey }.filter { it.isNotBlank() }.toMutableSet()
        var added = 0
        for (uri in uris) {
            val key = uri.toString()
            if (key.isNotBlank() && !knownSources.add(key)) continue
            existing.add(0, importOne(context, uri, key))
            added++
        }
        if (added == 0) return existing
        while (existing.size > MAX_ITEMS) {
            val dropped = existing.removeAt(existing.lastIndex)
            dropped.file.delete()
        }
        save(context, existing)
        return existing
    }

    fun remove(context: Context, id: String): List<Item> {
        val current = list(context)
        current.firstOrNull { it.id == id }?.file?.delete()
        val remaining = current.filterNot { it.id == id }
        save(context, remaining)
        return remaining
    }

    fun clear(context: Context) {
        list(context).forEach { it.file.delete() }
        save(context, emptyList())
        storageDir(context).listFiles()?.forEach { file ->
            if (file.isFile) file.delete()
        }
    }

    private fun importOne(context: Context, uri: Uri, sourceKey: String): Item {
        val displayName = guessName(context, uri)
        val id = "${System.currentTimeMillis()}_${displayName.hashCode().toUInt()}"
        val safeExt = displayName.substringAfterLast('.', "png").take(8)
        val fileName = "$id.$safeExt"
        val target = File(storageDir(context), fileName)
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть поток изображения" }
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        return Item(
            id = id,
            file = target,
            displayName = displayName,
            addedAtMs = System.currentTimeMillis(),
            sourceKey = sourceKey,
        )
    }

    private fun save(context: Context, items: List<Item>) {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("fileName", item.file.name)
                    .put("displayName", item.displayName)
                    .put("addedAtMs", item.addedAtMs)
                    .put("sourceKey", item.sourceKey),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, array.toString())
            .apply()
    }

    private fun storageDir(context: Context): File =
        File(context.filesDir, DIR).apply { mkdirs() }

    private fun streamExtra(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
    }

    private fun streamListExtra(intent: Intent): ArrayList<Uri>? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        }
    }

    private fun guessName(context: Context, uri: Uri): String {
        val cursorName = runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        }.getOrNull()
        val raw = cursorName ?: uri.lastPathSegment ?: "screenshot.png"
        return raw.substringAfterLast('/').ifBlank { "screenshot.png" }
    }
}
