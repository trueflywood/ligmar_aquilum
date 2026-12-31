package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank

/**
 * Мир I/II на строке «Мир:» в полосе требований.
 *
 * Серые римские палочки Tesseract иногда читает как «1». Цифра «1» и римская I
 * на карточке выглядят по-разному: у мира I одна палочка, у мира II две.
 * Считаем только узкие вертикальные штрихи в конце короткой строки требований.
 */
internal object WorldRequirementGlyph {
    fun read(image: ArgbImage): ItemRank {
        if (image.width < 40 || image.height < 24) return ItemRank.UNKNOWN
        val searchW = (image.width * 0.48f).toInt().coerceIn(40, image.width)
        val lum = IntArray(image.width * image.height)
        for (i in lum.indices) {
            val p = image.pixels[i]
            lum[i] = maxOf((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
        }
        val bg = medianLeft(lum, image.width, image.height, searchW)
        val inkThr = bg + 14
        val rowInk = IntArray(image.height)
        for (y in 0 until image.height) {
            var n = 0
            val row = y * image.width
            for (x in 0 until searchW) {
                if (lum[row + x] > inkThr) n++
            }
            rowInk[y] = n
        }

        var y = 0
        while (y < image.height) {
            if (rowInk[y] < 3) {
                y++
                continue
            }
            val y0 = y
            while (y < image.height && rowInk[y] >= 3) y++
            val y1 = y - 1
            val rank = readLine(lum, image.width, searchW, inkThr, y0, y1)
            if (rank == ItemRank.I || rank == ItemRank.II) return rank
        }
        return ItemRank.UNKNOWN
    }

    private fun readLine(
        lum: IntArray,
        width: Int,
        searchW: Int,
        inkThr: Int,
        y0: Int,
        y1: Int,
    ): ItemRank {
        val lineH = y1 - y0 + 1
        if (lineH < 8) return ItemRank.UNKNOWN
        val cols = IntArray(searchW)
        for (y in y0..y1) {
            val row = y * width
            for (x in 0 until searchW) {
                if (lum[row + x] > inkThr) cols[x]++
            }
        }
        val strokeThr = maxOf(2, lineH * 40 / 100)
        var right = -1
        var left = -1
        for (x in 0 until searchW) {
            if (cols[x] >= 2) {
                if (left < 0) left = x
                right = x
            }
        }
        if (left < 0 || right - left < lineH) return ItemRank.UNKNOWN
        // «Мир: II» — короткая строка. Длинные статы вроде «Защита [22 - 69]» не разбираем.
        if (right - left > lineH * 9 / 2) return ItemRank.UNKNOWN
        if (right > searchW * 72 / 100) return ItemRank.UNKNOWN

        val maxStrokeW = maxOf(3, lineH * 28 / 100)
        val window = maxOf(8, lineH * 115 / 100)
        val x0 = (right - window + 1).coerceAtLeast(0)
        val peaks = ArrayList<Peak>()
        var inPeak = false
        var start = 0
        for (x in x0..right + 1) {
            val on = x <= right && cols[x] >= strokeThr
            if (on && !inPeak) {
                inPeak = true
                start = x
            } else if (!on && inPeak) {
                inPeak = false
                peaks += Peak(start, x - 1)
            }
        }
        val narrow = peaks.filter { it.width in 1..maxStrokeW }
        if (narrow.isEmpty()) return ItemRank.UNKNOWN
        if (narrow.last().x1 < right - 2) return ItemRank.UNKNOWN

        val group = ArrayList<Peak>()
        group += narrow.last()
        val maxGap = maxOf(3, lineH / 4)
        for (i in narrow.lastIndex - 1 downTo 0) {
            val gap = group.first().x0 - narrow[i].x1 - 1
            if (gap in 1..maxGap) group.add(0, narrow[i]) else break
        }
        if (group.size !in 1..2) return ItemRank.UNKNOWN
        if (group.size == 2) {
            val spread = kotlin.math.abs(group[0].width - group[1].width)
            if (spread > maxOf(2, lineH / 8)) return ItemRank.UNKNOWN
        }
        var gapLeft = 0
        var x = group.first().x0 - 1
        while (x >= x0 && cols[x] < strokeThr) {
            gapLeft++
            x--
        }
        if (gapLeft < 2) return ItemRank.UNKNOWN
        // Перед штрихами должна остаться подпись «Мир:», а не одна палочка у края.
        if (group.first().x0 - left < lineH) return ItemRank.UNKNOWN
        return if (group.size == 2) ItemRank.II else ItemRank.I
    }

    private fun medianLeft(lum: IntArray, width: Int, height: Int, searchW: Int): Int {
        val sample = IntArray(searchW * height)
        var n = 0
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until searchW) sample[n++] = lum[row + x]
        }
        sample.sort()
        return sample[n / 2]
    }

    private data class Peak(val x0: Int, val x1: Int) {
        val width: Int get() = x1 - x0 + 1
    }
}
