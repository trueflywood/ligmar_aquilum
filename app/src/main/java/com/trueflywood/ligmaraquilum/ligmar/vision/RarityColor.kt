package com.trueflywood.ligmaraquilum.ligmar.vision

/**
 * Классификация пикселя рамки иконки по HSV (редкость Ligmar).
 */
enum class RarityColorClass(val boost: Float) {
    LEGENDARY(3.2f),
    EPIC(3.0f),
    RARE(2.5f),
    UNCOMMON(2.2f),
    COMMON_DARK(1.0f),
    COMMON_LIGHT(1.0f),
}

internal object RarityColor {
    fun classify(argb: Int): RarityColorClass? {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val h = when {
            delta < 1e-6f -> 0f
            max == r -> ((60f * ((g - b) / delta)) + 360f) % 360f
            max == g -> (60f * ((b - r) / delta)) + 120f
            else -> (60f * ((r - g) / delta)) + 240f
        }
        val s = if (max <= 0f) 0f else delta / max
        val v = max

        return when {
            h in 25f..55f && s >= 0.45f && v >= 0.40f -> RarityColorClass.LEGENDARY
            h in 250f..295f && s >= 0.45f && v >= 0.35f -> RarityColorClass.EPIC
            h in 210f..245f && s >= 0.45f && v >= 0.35f -> RarityColorClass.RARE
            h in 90f..160f && s >= 0.35f && v >= 0.30f -> RarityColorClass.UNCOMMON
            h in 220f..250f && s in 0.30f..0.55f && v in 0.10f..0.35f -> RarityColorClass.COMMON_DARK
            kotlin.math.abs(r - g) < 0.05f &&
                kotlin.math.abs(g - b) < 0.08f &&
                v in 0.45f..0.75f &&
                s <= 0.20f &&
                b >= g -> RarityColorClass.COMMON_LIGHT
            else -> null
        }
    }
}
