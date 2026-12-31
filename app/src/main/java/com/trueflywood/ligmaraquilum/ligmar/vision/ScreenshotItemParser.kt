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
            val continuation = frame.role == Frame.Role.BOTTOM
            val roi = if (continuation) {
                TextRegionCropper.forContinuation(frame.image, crop?.bounds)
            } else {
                TextRegionCropper.forItemCard(frame.image, frameIcon)
            }
            var roiText = textRecognizer.recognize(roi).fullText
            if (!continuation && !textParser.hasPowerLine(roiText)) {
                // На мелком тексте строка мощи иногда теряется; пробуем другой масштаб.
                TextRegionCropper.retryForItemCard(frame.image, frameIcon)?.let { retry ->
                    val retryText = textRecognizer.recognize(retry).fullText
                    if (textParser.hasPowerLine(retryText)) roiText = retryText
                }
            }
            appendOcr(ocrChunks, roiText)
            retryBrokenRequirementStats(ocrChunks, roi, roiText)

            // Нижняя полоса: только строки требований, без повторных статов.
            if (frame.role != Frame.Role.TOP) {
                val band = if (continuation) {
                    TextRegionCropper.continuationRequirementsBand(frame.image, crop?.bounds)
                } else {
                    TextRegionCropper.requirementsBand(frame.image, frameIcon)
                }
                val bandText = textRecognizer.recognize(band).fullText
                appendRequirementsOcr(ocrChunks, bandText)
                retryBrokenRequirementStats(ocrChunks, band, bandText)
            }
        }

        var iconTier: ItemRank = ItemRank.UNKNOWN
        var iconEnchant: Int? = null
        var orangeTier = ItemRank.UNKNOWN
        if (crop != null) {
            val icon = iconSource.image.crop(crop.bounds)
            val badge = TextRegionCropper.iconTierBadge(icon)
            orangeTier = IconTierBadge.readOrangePlate(badge)
            iconTier = if (orangeTier != ItemRank.UNKNOWN) {
                orangeTier
            } else {
                // Мелкий белый чип: upsample+binarize, иначе Tess часто молчит.
                val badgeForOcr = IconTierBadge.preprocessForOcr(badge)
                IconTierBadge.read(badge, textRecognizer.recognize(badgeForOcr).fullText)
            }
            // Заточка с иконки — только при уверенном зелёном бейдже `+N`.
            // Tooltip OCR остаётся основным источником; угол без заточки
            // (стрелка апгрейда / ромб сокета / арт) не должен выдумывать +N.
            val enchantBadge = TextRegionCropper.iconEnchantBadge(icon)
            iconEnchant = IconEnchantBadge.read(
                enchantBadge,
                textRecognizer.recognize(enchantBadge).fullText,
            )
        }

        val joined = OcrTextNormalizer.dedupeLines(ocrChunks.joinToString("\n"))
        // Оранжевый «VIII» OCR читает как «У!», «11», «1И», а нормализатор уже
        // превратил это в чистую римскую. Чётко прочитанная пластина надёжнее.
        val ocrText = if (orangeTier != ItemRank.UNKNOWN) {
            OcrTextNormalizer.replaceTooltipTier(joined, orangeTier.label)
        } else {
            joined
        }
        // Бейдж: нет римской в tooltip («Уровень — Редкий») или префикс —
        // незнакомый мусор. Известный OCR-мусор (`1И`→III, `1\`/`1\M`→IV)
        // уже канонизирован парсером — не затираем визуальным III.
        val prefix = OcrTextNormalizer.tooltipTierPrefix(ocrText)
        val understood = OcrTextNormalizer.tooltipTierPrefixIsCleanRoman(ocrText) ||
            OcrTextNormalizer.looksLikeGarbledRomanToken(prefix)
        val knownTier = if (iconTier != ItemRank.UNKNOWN && !understood) {
            iconTier
        } else {
            ItemRank.UNKNOWN
        }
        var parsed = textParser.parse(ocrText, knownTier = knownTier)
        if (iconTier != ItemRank.UNKNOWN && (parsed.tier == ItemRank.UNKNOWN || !understood)) {
            parsed = parsed.copy(tier = iconTier)
        }
        if (parsed.tier != ItemRank.UNKNOWN) {
            val restored = OcrTextNormalizer.restoreTooltipTier(parsed.rawOcrText, parsed.tier)
            if (restored != parsed.rawOcrText) {
                parsed = parsed.copy(rawOcrText = restored)
            }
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
        parsed = correctWorldFromGlyph(parsed, frames, crop?.bounds)
        return parsed.copy(
            iconBounds = crop?.bounds,
            confidence = blendConfidence(parsed.confidence, crop != null),
        )
    }

    /**
     * OCR «Мир: 1» — это мир I. На карточке две отдельные палочки значат мир II,
     * даже если распознаватель отдал одну цифру. Одну палочку не повышаем.
     */
    private fun correctWorldFromGlyph(
        parsed: ParsedItem,
        frames: List<Frame>,
        iconBounds: IntRect?,
    ): ParsedItem {
        val world = parsed.requirements.world
        if (world != null && world != ItemRank.I && world != ItemRank.UNKNOWN) return parsed
        var sawTwo = false
        var sawOne = false
        for (frame in frames) {
            val frameIcon = when (frame.role) {
                Frame.Role.FULL, Frame.Role.TOP -> iconBounds
                Frame.Role.BOTTOM -> null
            }
            val continuation = frame.role == Frame.Role.BOTTOM
            val regions = listOf(
                if (continuation) {
                    TextRegionCropper.continuationRequirementsBand(frame.image, iconBounds)
                } else {
                    TextRegionCropper.requirementsBand(frame.image, frameIcon)
                },
                if (continuation) {
                    TextRegionCropper.forContinuation(frame.image, iconBounds)
                } else {
                    TextRegionCropper.forItemCard(frame.image, frameIcon)
                },
            )
            for (region in regions) {
                when (WorldRequirementGlyph.read(region)) {
                    ItemRank.II -> sawTwo = true
                    ItemRank.I -> sawOne = true
                    else -> Unit
                }
            }
        }
        // Одна палочка на любом кропе сильнее: не поднимаем мир I до II из-за шума.
        if (!sawTwo || sawOne) return parsed
        return parsed.copy(
            requirements = parsed.requirements.copy(world = ItemRank.II),
            rawOcrText = replaceWorldLine(parsed.rawOcrText, "II"),
        )
    }

    private fun replaceWorldLine(text: String, roman: String): String =
        text.lines().joinToString("\n") { line ->
            if (line.trim().startsWith("Мир", ignoreCase = true) ||
                line.trim().startsWith("мир", ignoreCase = true)
            ) {
                "Мир: $roman"
            } else {
                line
            }
        }

    /** Шапка карточки и иконка на одном кадре — для проверки пары top+bottom. */
    suspend fun inspect(image: ArgbImage): ScreenshotGrouper.FrameContent {
        val crop = cropper.find(image)
        val text = textRecognizer.recognize(TextRegionCropper.forItemCard(image, crop?.bounds)).fullText
        return ScreenshotGrouper.FrameContent(
            hasHeader = textParser.hasCardHeader(text),
            hasIcon = crop != null,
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
            l == "требования" || l.startsWith("мир") || l.startsWith("класс") ||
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

    /**
     * Красные цифры невыполненного требования OCR читает обрывком (`Сила: 5^`).
     * Перечитываем ту же область по самому яркому каналу и дописываем чистые строки.
     */
    private suspend fun retryBrokenRequirementStats(
        chunks: MutableList<String>,
        region: ArgbImage,
        text: String,
    ) {
        if (text.lineSequence().none { ItemCardTextParser.isBrokenRequirementStat(it) }) return
        val retry = textRecognizer.recognize(TextRegionCropper.brightestChannel(region)).fullText
        val clean = ItemCardTextParser.cleanRequirementStats(retry)
        if (clean.isEmpty()) return
        chunks += (listOf("Требования") + clean).joinToString("\n")
    }

    private fun isStatNoiseLine(line: String): Boolean {
        val lower = line.lowercase()
        if (lower.startsWith("+")) return true
        if (Regex("""^\d+\s+(маг|физ)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) return true
        if (lower.contains("метк") || lower.contains("ловкост")) return true
        // «+2 Интеллект» уже отсечён; «Интеллект: 20» в требованиях — оставляем.
        return false
    }

    private fun blendConfidence(textConfidence: Float, hasIcon: Boolean): Float {
        val iconPart = if (hasIcon) 0.25f else 0f
        return (textConfidence * 0.75f + iconPart).coerceIn(0f, 1f)
    }
}

/** Утилита IoU для скоринга bbox в тестах. */
fun IntRect.iou(other: IntRect): Float = IconCropper.iou(this, other)
