package com.trueflywood.ligmaraquilum.ligmar.vision

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device OCR через ML Kit Text Recognition (Latin script model).
 *
 * Цифры, мощь, tier и часть латиницы читаются стабильно; кириллица — best-effort
 * у текущего bundled-модели. Парсер [ItemCardTextParser] рассчитан на шумный OCR.
 * При необходимости позже можно заменить на tess-two (rus) за тем же интерфейсом.
 */
class MlKitTextRecognizer : TextRecognizer {
    private val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun recognize(image: ArgbImage): RecognitionResult {
        val bitmap = image.toBitmap()
        return recognizeBitmap(bitmap)
    }

    suspend fun recognizeBitmap(bitmap: Bitmap): RecognitionResult {
        val input = InputImage.fromBitmap(bitmap, 0)
        val text = suspendCancellableCoroutine { cont ->
            client.process(input)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
        val lines = text.textBlocks
            .flatMap { it.lines }
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
        return RecognitionResult(lines = lines, fullText = text.text.orEmpty())
    }

    fun close() {
        client.close()
    }
}

internal fun ArgbImage.toBitmap(): Bitmap {
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, width, 0, 0, width, height)
    return bmp
}

fun argbImageFromBitmap(bitmap: Bitmap): ArgbImage {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    return ArgbImage(w, h, pixels)
}
