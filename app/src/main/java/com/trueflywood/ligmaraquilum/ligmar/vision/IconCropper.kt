package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect

/**
 * Ищет цветную рамку иконки предмета на скрине tooltip и возвращает bbox
 * «заподлицо» с внешней границей рамки (без полей снаружи).
 */
class IconCropper(
    private val minPerimeterLeftRight: Float = 0.70f,
    private val minPerimeterTopBottom: Float = 0.55f,
) {
    data class Result(
        val bounds: IntRect,
        val colorClass: RarityColorClass,
        val score: Float,
    )

    fun find(image: ArgbImage): Result? {
        val w = image.width
        val h = image.height
        val x0 = (w * 0.55f).toInt()
        var best: Result? = null
        var bestMask: BooleanArray? = null

        for (colorClass in RarityColorClass.entries) {
            val mask = BooleanArray(w * h)
            var count = 0
            for (y in 0 until h) {
                for (x in x0 until w) {
                    val c = RarityColor.classify(image.getPixel(x, y))
                    if (c == colorClass) {
                        mask[y * w + x] = true
                        count++
                    }
                }
            }
            if (count < 400) continue

            val candidate = searchMask(mask, w, h, x0, colorClass) ?: continue
            if (best == null || candidate.score > best.score) {
                best = candidate
                bestMask = mask
            }
        }

        val seed = best ?: return null
        val mask = bestMask ?: return seed
        val expanded = expandToOuter(mask, w, h, seed.bounds)
        return seed.copy(bounds = expanded)
    }

    fun crop(image: ArgbImage): Pair<ArgbImage, Result>? {
        val result = find(image) ?: return null
        return image.crop(result.bounds) to result
    }

    private fun searchMask(
        mask: BooleanArray,
        width: Int,
        height: Int,
        x0: Int,
        colorClass: RarityColorClass,
    ): Result? {
        val integral = buildIntegral(mask, width, height)
        val col = IntArray(width)
        for (y in 0 until height) {
            val row = y * width
            for (x in x0 until width) {
                if (mask[row + x]) col[x]++
            }
        }

        val peaks = ArrayList<Int>()
        for (x in (x0 + 1) until (width - 1)) {
            if (col[x] >= 35 && col[x] >= col[x - 1] && col[x] >= col[x + 1]) {
                peaks.add(x)
            }
        }
        if (peaks.isEmpty()) {
            val ranked = (x0 until width).sortedByDescending { col[it] }.take(20)
            peaks.addAll(ranked)
        }

        val cands = linkedSetOf<Int>()
        for (p in peaks) {
            for (dx in -3..1) {
                val x = p + dx
                if (x in x0 until width) cands.add(x)
            }
        }

        var best: Result? = null
        val boost = colorClass.boost
        for (bw in SEED_WIDTHS) {
            for (bh in SEED_HEIGHTS) {
                val maxT = height - bh
                if (maxT <= 0) continue
                for (left in cands) {
                    val right = left + bw
                    if (right > width) continue
                    var t = 0
                    while (t < maxT) {
                        val leftM = edgeMean(integral, width, left, t, 2, bh)
                        val rightM = edgeMean(integral, width, right - 2, t, 2, bh)
                        val topM = edgeMean(integral, width, left, t, bw, 2)
                        val botM = edgeMean(integral, width, left, t + bh - 2, bw, 2)
                        if (leftM >= minPerimeterLeftRight &&
                            rightM >= minPerimeterLeftRight &&
                            topM >= minPerimeterTopBottom &&
                            botM >= minPerimeterTopBottom
                        ) {
                            val per = (leftM + rightM + topM + botM) / 4f
                            val score = per * boost - t * 0.0005f
                            if (best == null || score > best.score) {
                                best = Result(
                                    bounds = IntRect(left, t, bw, bh),
                                    colorClass = colorClass,
                                    score = score,
                                )
                            }
                        }
                        t += 2
                    }
                }
            }
        }
        return best
    }

    private fun expandToOuter(
        mask: BooleanArray,
        width: Int,
        height: Int,
        seed: IntRect,
        maxExpand: Int = 14,
    ): IntRect {
        var left = seed.x
        var top = seed.y
        var right = seed.x + seed.width - 1
        var bottom = seed.y + seed.height - 1

        repeat(maxExpand) {
            if (left <= 0) return@repeat
            if (columnMean(mask, width, left - 1, top, bottom) >= 0.50f) left-- else return@repeat
        }
        repeat(maxExpand) {
            if (right >= width - 1) return@repeat
            if (columnMean(mask, width, right + 1, top, bottom) >= 0.50f) right++ else return@repeat
        }
        repeat(maxExpand) {
            if (top <= 0) return@repeat
            if (rowMean(mask, width, top - 1, left, right) >= 0.45f) top-- else return@repeat
        }
        repeat(maxExpand) {
            if (bottom >= height - 1) return@repeat
            if (rowMean(mask, width, bottom + 1, left, right) >= 0.45f) bottom++ else return@repeat
        }
        return IntRect(left, top, right - left + 1, bottom - top + 1)
    }

    private fun columnMean(mask: BooleanArray, width: Int, x: Int, y0: Int, y1: Int): Float {
        var sum = 0
        val n = y1 - y0 + 1
        if (n <= 0) return 0f
        for (y in y0..y1) if (mask[y * width + x]) sum++
        return sum.toFloat() / n
    }

    private fun rowMean(mask: BooleanArray, width: Int, y: Int, x0: Int, x1: Int): Float {
        var sum = 0
        val n = x1 - x0 + 1
        if (n <= 0) return 0f
        val row = y * width
        for (x in x0..x1) if (mask[row + x]) sum++
        return sum.toFloat() / n
    }

    companion object {
        private val SEED_WIDTHS = intArrayOf(168, 172, 167, 170, 165, 175, 160, 180)
        private val SEED_HEIGHTS = intArrayOf(190, 194, 180, 189, 188, 192, 176, 200)

        /** IoU двух прямоугольников (для тестов). */
        fun iou(a: IntRect, b: IntRect): Float {
            val x1 = maxOf(a.x, b.x)
            val y1 = maxOf(a.y, b.y)
            val x2 = minOf(a.right, b.right)
            val y2 = minOf(a.bottom, b.bottom)
            val inter = maxOf(0, x2 - x1) * maxOf(0, y2 - y1)
            val union = a.width * a.height + b.width * b.height - inter
            return if (union <= 0) 0f else inter.toFloat() / union
        }

        private fun buildIntegral(mask: BooleanArray, width: Int, height: Int): IntArray {
            val ii = IntArray((height + 1) * (width + 1))
            for (y in 1..height) {
                var rowSum = 0
                for (x in 1..width) {
                    if (mask[(y - 1) * width + (x - 1)]) rowSum++
                    ii[y * (width + 1) + x] = ii[(y - 1) * (width + 1) + x] + rowSum
                }
            }
            return ii
        }

        private fun rectSum(ii: IntArray, width: Int, x: Int, y: Int, w: Int, h: Int): Int {
            val stride = width + 1
            val x2 = x + w
            val y2 = y + h
            return ii[y2 * stride + x2] - ii[y * stride + x2] - ii[y2 * stride + x] + ii[y * stride + x]
        }

        private fun edgeMean(ii: IntArray, width: Int, x: Int, y: Int, w: Int, h: Int): Float {
            if (w <= 0 || h <= 0) return 0f
            val xx = x.coerceAtLeast(0)
            val yy = y.coerceAtLeast(0)
            val ww = w.coerceAtMost(width - xx)
            // height bound checked by caller via image height in search
            val area = ww * h
            if (area <= 0) return 0f
            return rectSum(ii, width, xx, yy, ww, h).toFloat() / area
        }
    }
}
