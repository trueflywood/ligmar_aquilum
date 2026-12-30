package com.trueflywood.ligmaraquilum

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.trueflywood.ligmaraquilum.ligmar.write.ItemImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Передаёт иконку в Aquilum через `content://` URI: файл из закрытой папки приложения
 * Aquilum по обычному пути прочитать не может. Право чтения выдаётся только на время вызова.
 */
class SharedItemImage internal constructor(
    context: Context,
    private val png: ByteArray,
    private val uriFor: (File) -> Uri,
) : ItemImage {
    private val app = context.applicationContext

    constructor(context: Context, png: ByteArray) : this(
        context,
        png,
        { file -> FileProvider.getUriForFile(context.applicationContext, "${context.packageName}.fileprovider", file) },
    )

    override fun <T> share(block: (source: String) -> T): T {
        val aquilum = AquilumApi(app).discover().packageName ?: throw IOException("Aquilum не найден")
        val dir = File(app.cacheDir, DIR).apply { mkdirs() }
        val file = File.createTempFile("icon-", ".png", dir)
        try {
            file.writeBytes(png)
            val uri = uriFor(file)
            app.grantUriPermission(aquilum, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                return block(uri.toString())
            } finally {
                app.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } finally {
            file.delete()
        }
    }

    companion object {
        internal const val DIR = "aquilum-images"

        /** Снимает копию иконки сразу: Bitmap может быть освобождён, пока идёт запись. */
        fun from(context: Context, bitmap: Bitmap?): SharedItemImage? {
            if (bitmap == null || bitmap.isRecycled) return null
            val out = ByteArrayOutputStream()
            val encoded = runCatching { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }.getOrDefault(false)
            if (!encoded || out.size() == 0) return null
            return SharedItemImage(context, out.toByteArray())
        }
    }
}
