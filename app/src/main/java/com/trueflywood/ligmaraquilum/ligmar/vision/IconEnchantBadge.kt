package com.trueflywood.ligmaraquilum.ligmar.vision

/**
 * Заточка `+N` на иконке: только уверенный бейдж (зелёный текст `+N`).
 *
 * OCR угла иконки часто выдумывает цифры из стрелки апгрейда, ромба сокета
 * или деталей арта — поэтому одного распознанного числа недостаточно.
 */
internal object IconEnchantBadge {
    private val PLUS_N = Regex("""^\+(\d{1,2})$""")

    /**
     * Разбор OCR бейджа: принимаем только чистый `+N` (плюс обязателен).
     * Несколько разных `+N` в тексте → неоднозначно → null.
     */
    fun parseOcr(text: String): Int? {
        val hits = LinkedHashSet<Int>()
        for (raw in text.lines()) {
            val line = OcrTextNormalizer.normalizeLine(raw.trim())
            if (line.isEmpty()) continue
            val n = PLUS_N.matchEntire(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (n in 1..20) hits += n
        }
        return hits.singleOrNull()
    }

    /** Ярко-зелёные пиксели, как у настоящего бейджа `+N` в Ligmar. */
    fun hasGreenInk(image: ArgbImage): Boolean {
        var green = 0
        val total = image.width * image.height
        if (total <= 0) return false
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if (isEnchantGreen(image.getPixel(x, y))) green++
            }
        }
        // Реальный `+2`/`+3` занимает заметную долю угла; стрелка апгрейда
        // в другой квадрант не попадает в [iconEnchantBadge].
        val minCount = 12.coerceAtMost(total / 4)
        return green >= minCount && green * 100 >= total * 2 // ≥2% площади
    }

    fun read(badgeImage: ArgbImage, ocrText: String): Int? {
        val value = parseOcr(ocrText) ?: return null
        if (!hasGreenInk(badgeImage)) return null
        return value
    }

    private fun isEnchantGreen(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        // Лайм/салатовый оверлей `+N`, не серый ромб и не фиолетовый арт.
        return g >= 150 && g >= r + 40 && g >= b + 40 && r <= 200
    }
}
