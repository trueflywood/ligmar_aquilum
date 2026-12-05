package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect

/**
 * Платформо-независимый ARGB буфер для JVM-тестов и Android (через конвертер из Bitmap).
 * Пиксели — packed ARGB int (`0xAARRGGBB`).
 */
class ArgbImage(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "empty image" }
        require(pixels.size >= width * height) { "pixel buffer too small" }
    }

    fun getPixel(x: Int, y: Int): Int = pixels[y * width + x]

    fun crop(bounds: IntRect): ArgbImage {
        val x = bounds.x.coerceIn(0, width - 1)
        val y = bounds.y.coerceIn(0, height - 1)
        val w = bounds.width.coerceAtMost(width - x).coerceAtLeast(1)
        val h = bounds.height.coerceAtMost(height - y).coerceAtLeast(1)
        val out = IntArray(w * h)
        for (row in 0 until h) {
            val src = (y + row) * width + x
            System.arraycopy(pixels, src, out, row * w, w)
        }
        return ArgbImage(w, h, out)
    }

    companion object {
        fun fromRgbBytes(width: Int, height: Int, rgb: ByteArray): ArgbImage {
            require(rgb.size >= width * height * 3)
            val pixels = IntArray(width * height)
            var i = 0
            for (p in pixels.indices) {
                val r = rgb[i].toInt() and 0xFF
                val g = rgb[i + 1].toInt() and 0xFF
                val b = rgb[i + 2].toInt() and 0xFF
                pixels[p] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                i += 3
            }
            return ArgbImage(width, height, pixels)
        }
    }
}
