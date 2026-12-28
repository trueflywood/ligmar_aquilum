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
    fun forItemCard(image: ArgbImage, iconBounds: IntRect?): ArgbImage {
        val w = image.width
        val h = image.height
        val left = (w * 0.03f).toInt().coerceAtLeast(0)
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
     * Нижняя полоса карточки (требования: Мир / Уровень) — отдельный проход OCR,
     * если основной ROI/контраст их пропускает.
     */
    fun requirementsBand(image: ArgbImage, iconBounds: IntRect?): ArgbImage {
        val w = image.width
        val h = image.height
        val left = (w * 0.03f).toInt().coerceAtLeast(0)
        val right = when {
            iconBounds != null ->
                (iconBounds.x + iconBounds.width * 0.35f).toInt()
                    .coerceIn(left + 64, (w * 0.82f).toInt())
            else -> (w * 0.75f).toInt()
        }
        val top = (h * 0.52f).toInt().coerceAtMost(h - 64)
        return image.crop(
            IntRect(
                x = left,
                y = top,
                width = (right - left).coerceAtLeast(64),
                height = (h - top).coerceAtLeast(64),
            ),
        )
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
