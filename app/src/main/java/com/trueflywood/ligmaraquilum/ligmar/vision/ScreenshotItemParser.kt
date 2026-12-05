package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem

/**
 * Пайплайн фазы 2b: кадр(ы) скрина → crop иконки + OCR → [ParsedItem].
 *
 * Для пары top+bottom OCR склеивает текст; иконка ищется на верхнем/полном кадре.
 * Дополнительно: нижняя полоса (требования) + бейдж III на иконке.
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
            appendOcr(ocrChunks, textRecognizer.recognize(roi).fullText)

            // Отдельный проход по низу карточки — «Требования / Мир / Уровень».
            if (frame.role != Frame.Role.TOP) {
                val band = TextRegionCropper.requirementsBand(frame.image, frameIcon)
                appendOcr(ocrChunks, textRecognizer.recognize(band).fullText)
            }
        }

        // Бейдж tier на иконке, если в тексте римская цифра потерялась (фиолетовый текст).
        var iconTier: ItemRank = ItemRank.UNKNOWN
        if (crop != null) {
            val icon = iconSource.image.crop(crop.bounds)
            val badge = TextRegionCropper.iconTierBadge(icon)
            val badgeText = textRecognizer.recognize(badge).fullText
            iconTier = extractRoman(badgeText)
        }

        val ocrText = ocrChunks.joinToString("\n")
        var parsed = textParser.parse(ocrText)
        if (parsed.tier == ItemRank.UNKNOWN && iconTier != ItemRank.UNKNOWN) {
            parsed = parsed.copy(tier = iconTier)
        }
        return parsed.copy(
            iconBounds = crop?.bounds,
            confidence = blendConfidence(parsed.confidence, crop != null),
        )
    }

    suspend fun parse(image: ArgbImage): ParsedItem =
        parse(listOf(Frame(image, Frame.Role.FULL)))

    private fun appendOcr(chunks: MutableList<String>, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        // Не дублируем полностью совпадающие куски от второго ROI.
        if (chunks.any { it.equals(trimmed, ignoreCase = true) }) return
        chunks += trimmed
    }

    private fun extractRoman(text: String): ItemRank {
        val token = Regex(
            """\b(VIII|VII|VI|IV|V|III|II|I)\b""",
            RegexOption.IGNORE_CASE,
        ).find(text)?.value
        return ItemRank.parse(token)
    }

    private fun blendConfidence(textConfidence: Float, hasIcon: Boolean): Float {
        val iconPart = if (hasIcon) 0.25f else 0f
        return (textConfidence * 0.75f + iconPart).coerceIn(0f, 1f)
    }
}

/** Утилита IoU для скоринга bbox в тестах. */
fun IntRect.iou(other: IntRect): Float = IconCropper.iou(this, other)
