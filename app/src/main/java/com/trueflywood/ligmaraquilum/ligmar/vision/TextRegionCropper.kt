package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect

/**
 * Вырезает ROI с текстом tooltip, чтобы OCR не читал весь экран / кнопки справа.
 */
object TextRegionCropper {
    /**
     * Основной текстовый столбец слева от иконки (имя, мощь, статы).
     * Правую границу держим чуть правее левого края иконки, чтобы не срезать длинные строки.
     */
    fun forItemCard(image: ArgbImage, iconBounds: IntRect?): ArgbImage =
        upscale(itemCardRegion(image, iconBounds), ocrScale(iconBounds))

    /** Та же область уменьшенного кадра в другом масштабе; `null` для обычных кадров. */
    fun retryForItemCard(image: ArgbImage, iconBounds: IntRect?): ArgbImage? {
        if (iconBounds == null || !isSmall(iconBounds)) return null
        val scale = (RETRY_ICON_WIDTH / iconBounds.width).coerceIn(1f, 3.5f)
        return upscale(itemCardRegion(image, iconBounds), scale)
    }

    private fun itemCardRegion(image: ArgbImage, iconBounds: IntRect?): ArgbImage {
        val w = image.width
        val h = image.height
        val left = leftEdge(w, iconBounds)
        val right = when {
            iconBounds != null -> {
                // Чуть захватываем под иконкой/рядом — требования и длинные лейблы.
                val soft = (iconBounds.x + iconBounds.width * 0.12f).toInt()
                soft.coerceIn(left + 64, (w * 0.78f).toInt())
            }
            else -> (w * 0.72f).toInt()
        }.coerceAtLeast(left + 64)
        val top = when {
            iconBounds != null -> (iconBounds.y - (h * 0.12f).toInt()).coerceAtLeast(0)
            else -> (h * 0.05f).toInt()
        }
        val bottom = h
        return image.crop(
            IntRect(
                x = left,
                y = top,
                width = (right - left).coerceAtLeast(64),
                height = (bottom - top).coerceAtLeast(64),
            ),
        )
    }

    /**
     * Нижний кадр прокрутки без иконки: масштаб текста тот же, что у верхнего кадра.
     */
    fun forContinuation(image: ArgbImage, topIconBounds: IntRect?): ArgbImage =
        upscale(forItemCard(image, null), ocrScale(topIconBounds))

    fun continuationRequirementsBand(image: ArgbImage, topIconBounds: IntRect?): ArgbImage =
        upscale(requirementsBand(image, null), ocrScale(topIconBounds))

    private fun isSmall(iconBounds: IntRect?): Boolean =
        iconBounds != null && iconBounds.width < SMALL_ICON_WIDTH

    /** Уменьшенный кадр: увеличиваем текст примерно до ширины области с экрана 1080p. */
    private fun ocrScale(iconBounds: IntRect?): Float {
        if (iconBounds == null || !isSmall(iconBounds)) return 1f
        return (OCR_ICON_WIDTH / iconBounds.width).coerceIn(1f, 3.5f)
    }

    /**
     * Текст карточки начинается примерно в 3,85 ширины иконки левее неё.
     * На плотно обрезанном уменьшенном кадре отступ 3% срезает первые буквы.
     */
    private fun leftEdge(width: Int, iconBounds: IntRect?): Int {
        val margin = (width * 0.03f).toInt().coerceAtLeast(0)
        if (iconBounds == null || !isSmall(iconBounds)) return margin
        return minOf(margin, (iconBounds.x - iconBounds.width * 4.0f).toInt()).coerceAtLeast(0)
    }

    /** Билинейное увеличение. */
    fun upscale(image: ArgbImage, scale: Float): ArgbImage {
        if (scale <= 1.01f) return image
        val sw = image.width
        val sh = image.height
        val w = (sw * scale).toInt()
        val h = (sh * scale).toInt()
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) / scale - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val y0 = fy.toInt()
            val y1 = minOf(sh - 1, y0 + 1)
            val wy = ((fy - y0) * 256).toInt()
            for (x in 0 until w) {
                val fx = ((x + 0.5f) / scale - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                val x0 = fx.toInt()
                val x1 = minOf(sw - 1, x0 + 1)
                val wx = ((fx - x0) * 256).toInt()
                val a = image.pixels[y0 * sw + x0]
                val b = image.pixels[y0 * sw + x1]
                val c = image.pixels[y1 * sw + x0]
                val d = image.pixels[y1 * sw + x1]
                var p = 0xFF shl 24
                var shift = 16
                while (shift >= 0) {
                    val top = ((a shr shift) and 0xFF) * (256 - wx) + ((b shr shift) and 0xFF) * wx
                    val bot = ((c shr shift) and 0xFF) * (256 - wx) + ((d shr shift) and 0xFF) * wx
                    val v = (top * (256 - wy) + bot * wy + 32768) shr 16
                    p = p or (v shl shift)
                    shift -= 8
                }
                out[y * w + x] = p
            }
        }
        return ArgbImage(w, h, out)
    }

    private const val SMALL_ICON_WIDTH = 150
    private const val OCR_ICON_WIDTH = 288f
    private const val RETRY_ICON_WIDTH = 220f

    /**
     * Нижняя полоса карточки (требования: Мир / Уровень) — отдельный проход OCR,
     * если основной ROI/контраст их пропускает.
     */
    fun requirementsBand(image: ArgbImage, iconBounds: IntRect?): ArgbImage {
        val w = image.width
        val h = image.height
        val left = leftEdge(w, iconBounds)
        val right = when {
            iconBounds != null ->
                (iconBounds.x + iconBounds.width * 0.35f).toInt()
                    .coerceIn(left + 64, (w * 0.82f).toInt())
            else -> (w * 0.75f).toInt()
        }
        val top = (h * 0.52f).toInt().coerceAtMost(h - 64)
        val band = image.crop(
            IntRect(
                x = left,
                y = top,
                width = (right - left).coerceAtLeast(64),
                height = (h - top).coerceAtLeast(64),
            ),
        )
        return upscale(band, ocrScale(iconBounds))
    }

    /** Серое изображение по самому яркому каналу: красный текст не теряется на тёмном фоне. */
    fun brightestChannel(image: ArgbImage): ArgbImage {
        val out = IntArray(image.width * image.height)
        for (i in out.indices) {
            val p = image.pixels[i]
            val v = maxOf((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
            out[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return ArgbImage(image.width, image.height, out)
    }

    /** Бейдж tier в левом верхнем углу иконки (римская цифра). */
    fun iconTierBadge(icon: ArgbImage): ArgbImage {
        val w = (icon.width * 0.42f).toInt().coerceAtLeast(16)
        val h = (icon.height * 0.32f).toInt().coerceAtLeast(16)
        return icon.crop(IntRect(0, 0, w.coerceAtMost(icon.width), h.coerceAtMost(icon.height)))
    }

    /** Бейдж заточки `+N` в правом нижнем углу иконки. */
    fun iconEnchantBadge(icon: ArgbImage): ArgbImage {
        val w = (icon.width * 0.48f).toInt().coerceAtLeast(16)
        val h = (icon.height * 0.34f).toInt().coerceAtLeast(16)
        val x = (icon.width - w).coerceAtLeast(0)
        val y = (icon.height - h).coerceAtLeast(0)
        return icon.crop(
            IntRect(
                x = x,
                y = y,
                width = w.coerceAtMost(icon.width - x),
                height = h.coerceAtMost(icon.height - y),
            ),
        )
    }
}
