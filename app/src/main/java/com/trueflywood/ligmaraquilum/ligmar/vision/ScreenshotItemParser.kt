package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem

/**
 * Пайплайн фазы 2b: кадр(ы) скрина → crop иконки + OCR → [ParsedItem].
 *
 * Для пары top+bottom OCR склеивает текст; иконка ищется на верхнем/полном кадре.
 * Дополнительно: нижняя полоса (только требования) + бейдж III на иконке.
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

            // Нижняя полоса: только строки требований, без повторных статов.
            if (frame.role != Frame.Role.TOP) {
                val band = TextRegionCropper.requirementsBand(frame.image, frameIcon)
                appendRequirementsOcr(ocrChunks, textRecognizer.recognize(band).fullText)
            }
        }

        var iconTier: ItemRank = ItemRank.UNKNOWN
        var iconEnchant: Int? = null
        if (crop != null) {
            val icon = iconSource.image.crop(crop.bounds)
            val badge = TextRegionCropper.iconTierBadge(icon)
            val badgeText = textRecognizer.recognize(badge).fullText
            iconTier = extractRoman(badgeText)
            // Заточка с иконки — только при уверенном зелёном бейдже `+N`.
            // Tooltip OCR остаётся основным источником; угол без заточки
            // (стрелка апгрейда / ромб сокета / арт) не должен выдумывать +N.
            val enchantBadge = TextRegionCropper.iconEnchantBadge(icon)
            iconEnchant = IconEnchantBadge.read(
                enchantBadge,
                textRecognizer.recognize(enchantBadge).fullText,
            )
        }

        val ocrText = OcrTextNormalizer.dedupeLines(ocrChunks.joinToString("\n"))
        var parsed = textParser.parse(ocrText)
        // Бейдж иконки: «П»/«ll» → II уже в extractRoman; подставляем, если текст tier UNKNOWN.
        if (parsed.tier == ItemRank.UNKNOWN && iconTier != ItemRank.UNKNOWN) {
            parsed = parsed.copy(tier = iconTier)
        }
        // Если OCR+бейдж всё ещё без тира — последний шанс по сырому тексту бейджа/OCR.
        if (parsed.tier == ItemRank.UNKNOWN) {
            val fromOcr = ItemRank.parse(ocrText.lines().firstOrNull { line ->
                val l = line.lowercase()
                l.contains("уровень") && !l.contains(':')
            })
            if (fromOcr != ItemRank.UNKNOWN) {
                parsed = parsed.copy(tier = fromOcr)
            }
        }
        if (parsed.enchant == null && iconEnchant != null) {
            parsed = parsed.copy(enchant = iconEnchant)
        }
        return parsed.copy(
            iconBounds = crop?.bounds,
            confidence = blendConfidence(parsed.confidence, crop != null),
            rawOcrText = ocrText,
        )
    }

    suspend fun parse(image: ArgbImage): ParsedItem =
        parse(listOf(Frame(image, Frame.Role.FULL)))

    private fun appendOcr(chunks: MutableList<String>, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (chunks.any { it.equals(trimmed, ignoreCase = true) }) return
        chunks += trimmed
    }

    /** Из bottom ROI оставляем только блок требований / Мир / Уровень. */
    private fun appendRequirementsOcr(chunks: MutableList<String>, text: String) {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return
        val existing = chunks
            .flatMap { it.lines() }
            .map { OcrTextNormalizer.foldForMatch(it) }
            .filter { it.isNotEmpty() }
            .toHashSet()

        val start = lines.indexOfFirst {
            val l = it.lowercase()
            l == "требования" || l.startsWith("мир") ||
                (l.startsWith("уровень") && (':' in it || it.any { ch -> ch.isDigit() }))
        }
        if (start < 0) return

        val picked = ArrayList<String>()
        for (line in lines.drop(start)) {
            if (isStatNoiseLine(line)) continue
            val key = OcrTextNormalizer.foldForMatch(line)
            if (key.isNotEmpty() && key in existing) continue
            if (key.isNotEmpty()) existing += key
            picked += line
        }
        if (picked.isEmpty()) return
        val block = picked.joinToString("\n")
        if (chunks.any { it.equals(block, ignoreCase = true) }) return
        chunks += block
    }

    private fun isStatNoiseLine(line: String): Boolean {
        val lower = line.lowercase()
        if (lower.startsWith("+")) return true
        if (Regex("""^\d+\s+(маг|физ)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) return true
        if (lower.contains("метк") || lower.contains("ловкост")) return true
        // «+2 Интеллект» уже отсечён; «Интеллект: 20» в требованиях — оставляем.
        return false
    }

    private fun extractRoman(text: String): ItemRank {
        val raw = text.trim()
        if (raw.isEmpty()) return ItemRank.UNKNOWN
        // Бейдж II часто как «П» / «ll»; IV — `|\\` / `|V`.
        if (OcrTextNormalizer.looksLikeIiJunk(raw) || raw.equals("П", ignoreCase = true)) {
            return ItemRank.II
        }
        if (OcrTextNormalizer.looksLikeIvJunk(raw)) return ItemRank.IV
        val normalized = OcrTextNormalizer.normalizeLine(raw)
        if (OcrTextNormalizer.looksLikeIiJunk(normalized) ||
            normalized.equals("II", ignoreCase = true) ||
            normalized.equals("П", ignoreCase = true)
        ) {
            return ItemRank.II
        }
        if (normalized.contains('Ш') || normalized.contains('ш')) return ItemRank.III
        if (OcrTextNormalizer.looksLikeIvJunk(normalized) ||
            normalized.equals("IV", ignoreCase = true)
        ) {
            return ItemRank.IV
        }
        val token = Regex(
            """\b(VIII|VII|VI|IV|V|III|II|I)\b""",
            RegexOption.IGNORE_CASE,
        ).find(normalized)?.value
        return ItemRank.parse(token)
    }

    private fun blendConfidence(textConfidence: Float, hasIcon: Boolean): Float {
        val iconPart = if (hasIcon) 0.25f else 0f
        return (textConfidence * 0.75f + iconPart).coerceIn(0f, 1f)
    }
}

/** Утилита IoU для скоринга bbox в тестах. */
fun IntRect.iou(other: IntRect): Float = IconCropper.iou(this, other)
