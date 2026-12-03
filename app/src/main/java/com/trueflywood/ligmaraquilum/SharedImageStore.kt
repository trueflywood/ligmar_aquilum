package com.trueflywood.ligmaraquilum

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * Принимает изображение из системного Share / «Отправить»
 * и копирует его во внутренний кэш приложения.
 */
object SharedImageStore {
    data class Result(
        val file: File,
        val sourceUri: Uri,
        val displayName: String,
    )

    fun extractStreamUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> streamExtra(intent)
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = streamListExtra(intent)
                list?.firstOrNull()
            }
            else -> null
        }
    }

    fun importFromShare(context: Context, uri: Uri): Result {
        val name = guessName(context, uri)
        val dir = File(context.cacheDir, "shared_images").apply { mkdirs() }
        val target = File(dir, "latest_${System.currentTimeMillis()}_$name")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть поток изображения" }
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        // Удаляем старые копии, оставляем последнюю
        dir.listFiles()
            ?.filter { it != target && it.isFile }
            ?.forEach { it.delete() }
        return Result(file = target, sourceUri = uri, displayName = name)
    }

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
