package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect

/**
 * Вырезает ROI с текстом tooltip (слева от иконки), чтобы OCR не читал весь экран.
 */
object TextRegionCropper {
    fun forItemCard(image: ArgbImage, iconBounds: IntRect?): ArgbImage {
        val w = image.width
        val h = image.height
        val left = (w * 0.04f).toInt().coerceAtLeast(0)
        val right = when {
            iconBounds != null -> (iconBounds.x - (w * 0.02f).toInt()).coerceAtMost(w)
            else -> (w * 0.62f).toInt()
        }.coerceAtLeast(left + 64)
        val top = when {
            iconBounds != null -> (iconBounds.y - (h * 0.08f).toInt()).coerceAtLeast(0)
            else -> (h * 0.08f).toInt()
        }
        val bottom = h
        val box = IntRect(
            x = left,
            y = top,
            width = (right - left).coerceAtLeast(64),
            height = (bottom - top).coerceAtLeast(64),
        )
        return image.crop(box)
    }
}
