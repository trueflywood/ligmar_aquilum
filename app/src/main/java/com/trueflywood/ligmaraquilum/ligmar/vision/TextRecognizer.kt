package com.trueflywood.ligmaraquilum.ligmar.vision

/**
 * Абстракция OCR: на устройстве — Tesseract rus (по умолчанию); в тестах — готовый текст / stub.
 */
interface TextRecognizer {
    /**
     * @return распознанные строки (порядок сверху вниз) и сырой объединённый текст.
     */
    suspend fun recognize(image: ArgbImage): RecognitionResult
}

data class RecognitionResult(
    val lines: List<String>,
    val fullText: String = lines.joinToString("\n"),
)

/** Заглушка / фикстурный OCR для JVM-тестов. */
class FixtureTextRecognizer(
    private val text: String,
) : TextRecognizer {
    override suspend fun recognize(image: ArgbImage): RecognitionResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return RecognitionResult(lines = lines, fullText = text)
    }
}
