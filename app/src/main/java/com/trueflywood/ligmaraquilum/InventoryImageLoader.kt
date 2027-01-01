package com.trueflywood.ligmaraquilum

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONObject

/**
 * Читает иконку предмета из Aquilum методом `export_image`.
 * Файл приходит по локальному `content://` URI, сеть не используется.
 * Ошибка, отсутствие файла или старый Aquilum без метода — null, экран не ломается.
 */
class InventoryImageLoader(
    context: Context,
    private val api: AquilumApi,
) {
    private val app = context.applicationContext
    private val bitmaps = HashMap<String, Bitmap?>()
    @Volatile private var missingMethod = false

    fun bitmap(path: String): Bitmap? {
        if (missingMethod) return null
        synchronized(bitmaps) {
            if (bitmaps.containsKey(path)) return bitmaps[path]
        }
        val loaded = load(path)
        synchronized(bitmaps) {
            bitmaps[path] = loaded
        }
        return loaded
    }

    fun forgetFailures() {
        missingMethod = false
        synchronized(bitmaps) {
            bitmaps.entries.removeAll { it.value == null }
        }
    }

    private fun load(path: String): Bitmap? {
        return try {
            val response = api.exportImage(path)
            if (!response.ok) {
                if (response.error.orEmpty().contains("Неизвестный инструмент")) missingMethod = true
                return null
            }
            val result = response.result as? JSONObject ?: return null
            val uri = result.optString("uri").trim()
            if (!uri.startsWith("content://")) return null
            val bytes = app.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } ?: return null
            if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
