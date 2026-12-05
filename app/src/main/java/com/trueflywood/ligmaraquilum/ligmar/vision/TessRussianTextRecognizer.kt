package com.trueflywood.ligmaraquilum.ligmar.vision

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * On-device OCR через Tesseract4Android с языком `rus`.
 * ML Kit latin не читает кириллицу tooltip Ligmar — этот путь основной.
 */
class TessRussianTextRecognizer(
    context: Context,
) : TextRecognizer, AutoCloseable {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private var api: TessBaseAPI? = null

    override suspend fun recognize(image: ArgbImage): RecognitionResult {
        val bitmap = image.toBitmap()
        return recognizeBitmap(bitmap)
    }

    suspend fun recognizeBitmap(bitmap: Bitmap): RecognitionResult = withContext(Dispatchers.Default) {
        mutex.withLock {
            val tess = ensureApiLocked()
            tess.setImage(bitmap)
            val raw = tess.getUTF8Text().orEmpty().trim()
            tess.clear()
            val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
            RecognitionResult(lines = lines, fullText = raw)
        }
    }

    private fun ensureApiLocked(): TessBaseAPI {
        api?.let { return it }
        val dataPath = prepareTessData(appContext)
        val tess = TessBaseAPI()
        val ok = tess.init(dataPath, "rus")
        if (!ok) {
            tess.recycle()
            error("Tesseract init failed (rus) at $dataPath")
        }
        tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
        api = tess
        return tess
    }

    override fun close() {
        api?.recycle()
        api = null
    }

    companion object {
        private const val ASSET_TRAINED = "tessdata/rus.traineddata"
        private const val LANG_FILE = "rus.traineddata"

        /** Копирует `rus.traineddata` из assets в filesDir/tesseract/tessdata/. */
        fun prepareTessData(context: Context): String {
            val root = File(context.filesDir, "tesseract")
            val tessdata = File(root, "tessdata")
            if (!tessdata.exists()) tessdata.mkdirs()
            val dest = File(tessdata, LANG_FILE)
            if (!dest.exists() || dest.length() == 0L) {
                context.assets.open(ASSET_TRAINED).use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
            }
            return root.absolutePath
        }
    }
}
