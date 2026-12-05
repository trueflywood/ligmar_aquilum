package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem

/**
 * Пайплайн фазы 2b: кадр(ы) скрина → crop иконки + OCR → [ParsedItem].
 *
 * Для пары top+bottom OCR склеивает текст; иконка ищется на верхнем/полном кадре.
 */
class ScreenshotItemParser(
    private val cropper: IconCropper = IconCropper(),
    private val textRecognizer: TextRecognizer,
    private val textParser: ItemCardTextParser = ItemCardTextParser(),
) {
    data class Frame(
        val image: ArgbImage,
        val role: Role = Role.FULL,
    ) {
        enum class Role { FULL, TOP, BOTTOM }
    }

    suspend fun parse(frames: List<Frame>): ParsedItem {
        require(frames.isNotEmpty()) { "no frames" }
        val iconSource = frames.firstOrNull {
            it.role == Frame.Role.FULL || it.role == Frame.Role.TOP
        } ?: frames.first()

        val crop = cropper.find(iconSource.image)
        val ocrChunks = ArrayList<String>()
        for (frame in frames) {
            val frameIcon = when (frame.role) {
                Frame.Role.FULL, Frame.Role.TOP -> crop?.bounds
                Frame.Role.BOTTOM -> null
            }
            val roi = TextRegionCropper.forItemCard(frame.image, frameIcon)
            val result = textRecognizer.recognize(roi)
            if (result.fullText.isNotBlank()) ocrChunks += result.fullText.trim()
        }
        val ocrText = ocrChunks.joinToString("\n")
        val parsed = textParser.parse(ocrText)
        return parsed.copy(
            iconBounds = crop?.bounds,
            confidence = blendConfidence(parsed.confidence, crop != null),
        )
    }

    suspend fun parse(image: ArgbImage): ParsedItem =
        parse(listOf(Frame(image, Frame.Role.FULL)))

    private fun blendConfidence(textConfidence: Float, hasIcon: Boolean): Float {
        val iconPart = if (hasIcon) 0.25f else 0f
        return (textConfidence * 0.75f + iconPart).coerceIn(0f, 1f)
    }
}

/** Утилита IoU для скоринга bbox в тестах. */
fun IntRect.iou(other: IntRect): Float = IconCropper.iou(this, other)
