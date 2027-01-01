package com.trueflywood.ligmaraquilum

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryIconTrace
import org.json.JSONObject

/**
 * Читает иконку предмета из Aquilum методом `export_image`.
 * Файл приходит по локальному `content://` URI, сеть не используется.
 * Ошибка, отсутствие файла или старый Aquilum без метода — картинки нет, экран не ломается.
 * Ход каждой попытки остаётся в [Outcome.trace] для лога совета.
 */
class InventoryImageLoader(
    context: Context,
    private val api: AquilumApi,
) {
    data class Outcome(
        val bitmap: Bitmap?,
        val trace: InventoryIconTrace,
    )

    private val app = context.applicationContext
    private val cached = HashMap<String, Outcome>()
    @Volatile private var missingMethod = false

    fun load(
        path: String,
        notePath: String,
        place: String,
        label: String,
        cell: String,
    ): Outcome {
        if (missingMethod) {
            return Outcome(
                null,
                blank(notePath, place, label, cell, path).copy(
                    exportCalled = false,
                    error = "export_image уже ответил, что метода нет",
                ),
            )
        }
        synchronized(cached) {
            cached[path]?.let { hit ->
                return hit.copy(
                    trace = hit.trace.copy(
                        notePath = notePath,
                        place = place,
                        label = label,
                        cell = cell,
                        exportCalled = false,
                        fromCache = true,
                    ),
                )
            }
        }
        val loaded = fetch(path, notePath, place, label, cell)
        synchronized(cached) {
            cached[path] = loaded
        }
        return loaded
    }

    fun forgetFailures() {
        missingMethod = false
        synchronized(cached) {
            cached.entries.removeAll { it.value.bitmap == null }
        }
    }

    private fun fetch(
        path: String,
        notePath: String,
        place: String,
        label: String,
        cell: String,
    ): Outcome {
        val base = blank(notePath, place, label, cell, path).copy(exportCalled = true)
        return try {
            val response = api.exportImage(path)
            if (!response.ok) {
                val error = response.error?.takeIf { it.isNotBlank() } ?: "export_image ответил без текста ошибки"
                if (error.contains("Неизвестный инструмент")) missingMethod = true
                return Outcome(null, base.copy(responseOk = false, error = error))
            }
            val result = response.result as? JSONObject
                ?: return Outcome(null, base.copy(responseOk = true, error = "в ответе export_image нет объекта result"))
            val uri = result.optString("uri").trim()
            if (!uri.startsWith("content://")) {
                return Outcome(
                    null,
                    base.copy(responseOk = true, uri = uri.ifBlank { null }, error = "в ответе нет content:// uri"),
                )
            }
            val bytes = try {
                app.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
            } catch (error: Exception) {
                return Outcome(
                    null,
                    base.copy(
                        responseOk = true,
                        uri = uri,
                        streamOpened = false,
                        error = error.message ?: error.toString(),
                    ),
                )
            } ?: return Outcome(
                null,
                base.copy(responseOk = true, uri = uri, streamOpened = false, error = "поток content:// не открылся"),
            )
            if (bytes.isEmpty() || bytes.size > MAX_BYTES) {
                return Outcome(
                    null,
                    base.copy(
                        responseOk = true,
                        uri = uri,
                        streamOpened = true,
                        decoded = false,
                        error = if (bytes.isEmpty()) "поток пустой" else "картинка больше 8 МБ",
                    ),
                )
            }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            Outcome(
                bitmap,
                base.copy(
                    responseOk = true,
                    uri = uri,
                    streamOpened = true,
                    decoded = bitmap != null,
                    error = if (bitmap == null) "картинка не декодировалась" else null,
                ),
            )
        } catch (error: Exception) {
            Outcome(null, base.copy(error = error.message ?: error.toString()))
        }
    }

    private fun blank(
        notePath: String,
        place: String,
        label: String,
        cell: String,
        path: String,
    ) = InventoryIconTrace(
        notePath = notePath,
        place = place,
        label = label,
        cell = cell,
        file = path,
        exportCalled = false,
    )

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
