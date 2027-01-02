package com.trueflywood.ligmaraquilum

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryIconTrace
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryImageRetry
import org.json.JSONObject

/**
 * Читает иконку предмета из Aquilum методом `export_image`.
 * Файл приходит по локальному `content://` URI, сеть не используется.
 * Ошибка, отсутствие файла или старый Aquilum без метода — картинки нет, экран не ломается.
 * Если имя файла в базе не одно, один раз повторяет вызов с путём из текста отказа.
 * Ход каждой попытки остаётся в [Outcome.trace] для лога совета.
 */
class InventoryImageLoader(
    context: Context,
    api: AquilumApi,
    private val exportImage: (String) -> AquilumApi.Response = api::exportImage,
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
        val key = cacheKey(notePath, path)
        synchronized(cached) {
            cached[key]?.let { hit ->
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
            cached[key] = loaded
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
            val first = exportImage(path)
            if (!first.ok) {
                val error = first.error?.takeIf { it.isNotBlank() } ?: "export_image ответил без текста ошибки"
                if (error.contains("Неизвестный инструмент")) missingMethod = true
                val retryPath = InventoryImageRetry.closest(error, notePath)
                    ?.takeIf { it != path }
                    ?: return Outcome(null, base.copy(responseOk = false, error = error))
                return retry(base, error, retryPath)
            }
            decode(base, first)
        } catch (error: Exception) {
            Outcome(null, base.copy(error = error.message ?: error.toString()))
        }
    }

    private fun retry(base: InventoryIconTrace, firstError: String, retryPath: String): Outcome {
        val traced = base.copy(
            responseOk = false,
            error = firstError,
            firstError = firstError,
            retryPath = retryPath,
        )
        return try {
            val second = exportImage(retryPath)
            if (!second.ok) {
                val error = second.error?.takeIf { it.isNotBlank() } ?: "export_image ответил без текста ошибки"
                if (error.contains("Неизвестный инструмент")) missingMethod = true
                return Outcome(null, traced.copy(retryOk = false, retryError = error, error = error))
            }
            decode(traced.copy(retryOk = true), second)
        } catch (error: Exception) {
            val text = error.message ?: error.toString()
            Outcome(null, traced.copy(retryOk = false, retryError = text, error = text))
        }
    }

    private fun decode(base: InventoryIconTrace, response: AquilumApi.Response): Outcome {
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
        return Outcome(
            bitmap,
            base.copy(
                responseOk = true,
                uri = uri,
                streamOpened = true,
                decoded = bitmap != null,
                error = if (bitmap == null) "картинка не декодировалась" else null,
            ),
        )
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

    private fun cacheKey(notePath: String, path: String) = "$notePath\n$path"

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
