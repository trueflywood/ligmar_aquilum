package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank

/**
 * Тир I–VIII с белого бейджа в левом верхнем углу иконки.
 *
 * Tooltip часто даёт только «Уровень — Редкий» без римской цифры; бейдж на иконке
 * при этом читается Tess плохо (крохотный crop). Поэтому: OCR → визуальный
 * подсчёт вертикальных штрихов на светлой пластине.
 */
internal object IconTierBadge {
    private val ROMAN_TOKEN = Regex(
        """\b(VIII|VII|VI|IV|V|III|II|I)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Разбор OCR бейджа: «III», «Ш», «П»/«ll», `|V`, «lll».
     * Длинный tooltip (если stub подсунул весь ROI) игнорируем — иначе
     * «мир: I» из требований становится ложным тиром; тогда сработает [readVisual].
     */
    fun parseOcr(text: String): ItemRank {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return ItemRank.UNKNOWN
        for (line in lines) {
            if (!looksLikeBadgeToken(line)) continue
            val parsed = parseBadgeToken(line)
            if (parsed != ItemRank.UNKNOWN) return parsed
        }
        val raw = text.trim()
        if (lines.size == 1 && looksLikeBadgeToken(raw)) {
            return parseBadgeToken(raw)
        }
        return ItemRank.UNKNOWN
    }

    private fun looksLikeBadgeToken(line: String): Boolean {
        if (line.length > 12) return false
        val lower = line.lowercase()
        if (lower.contains("мощь") || lower.contains("уровень") || lower.contains("мир")) {
            return false
        }
        if (lower.contains("защит") || lower.contains("здоров") || lower.contains("треб")) {
            return false
        }
        return true
    }

    private fun parseBadgeToken(raw: String): ItemRank {
        if (raw.isEmpty()) return ItemRank.UNKNOWN
        OcrTextNormalizer.canonicalGarbledRoman(raw)?.let { roman ->
            val parsed = ItemRank.parse(roman)
            if (parsed != ItemRank.UNKNOWN) return parsed
        }

        val normalized = OcrTextNormalizer.normalizeLine(raw)
        if (normalized.isEmpty()) return ItemRank.UNKNOWN
        OcrTextNormalizer.canonicalGarbledRoman(normalized)?.let { roman ->
            val parsed = ItemRank.parse(roman)
            if (parsed != ItemRank.UNKNOWN) return parsed
        }
        // Только целый короткий токен, не «find в длинной строке».
        if (ROMAN_TOKEN.matchEntire(normalized) != null) {
            return ItemRank.parse(normalized)
        }
        return ItemRank.UNKNOWN
    }

    /**
     * Увеличивает и бинаризует бейдж перед OCR: мелкий белый чип с III
     * иначе Tess `rus` часто отдаёт пустую строку.
     */
    fun preprocessForOcr(badge: ArgbImage, scale: Int = 4): ArgbImage {
        val s = scale.coerceIn(2, 8)
        val w = badge.width * s
        val h = badge.height * s
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val sy = y / s
            for (x in 0 until w) {
                val sx = x / s
                val p = badge.getPixel(sx, sy)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val avg = (r + g + b) / 3
                // Тёмный текст на светлой пластине → чёрный; фон → белый.
                out[y * w + x] = if (avg < 160) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return ArgbImage(w, h, out)
    }

    /**
     * Визуальный fallback: светлая пластина бейджа + число вертикальных штрихов.
     * III vs IV: у IV средний штрих (ножка V) шире равных палочек III.
     */
    fun readVisual(badge: ArgbImage): ItemRank {
        val plate = findPlate(badge) ?: return readOrangePlate(badge)
        val (x0, y0, x1, y1) = plate
        val ink = ArrayList<Pair<Int, Int>>()
        for (y in y0..y1) {
            for (x in x0..x1) {
                val p = badge.getPixel(x, y)
                val avg = ((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF)
                if (avg / 3 < 155) ink += x to y
            }
        }
        if (ink.size < 5) return ItemRank.UNKNOWN

        val xmin = ink.minOf { it.first }
        val xmax = ink.maxOf { it.first }
        val width = xmax - xmin + 1
        val cols = IntArray(width)
        for ((x, _) in ink) cols[x - xmin]++
        val thr = maxOf(2, (cols.maxOrNull() ?: 0) * 40 / 100)
        val widths = ArrayList<Int>()
        var inPeak = false
        var start = 0
        for (i in 0..width) {
            val c = if (i < width) cols[i] else 0
            if (c >= thr && !inPeak) {
                inPeak = true
                start = i
            } else if (c < thr && inPeak) {
                inPeak = false
                widths += i - start
            }
        }
        val n = widths.size
        return when (n) {
            1 -> ItemRank.I
            2 -> {
                // II: две равные палочки. VI: широкая V и узкая I, [10, 3].
                if (widths[0] >= widths[1] * 2) ItemRank.VI
                else ItemRank.II
            }
            3 -> {
                // III: три равные палочки (spread 0–1).
                // IV = I+V: тонкая I слева, [3,4,5] / [3,5,5].
                // VI = V+I: две ножки V и узкая I, [4,5,3].
                val spread = widths.maxOrNull()!! - widths.minOrNull()!!
                if (spread < 2) ItemRank.III
                else if (widths[0] >= widths[2] && widths[1] >= widths[2] && widths[0] > 3) ItemRank.VI
                else ItemRank.IV
            }
            4 -> {
                // Шум/засечки: почти равные → III, иначе IV.
                val spread = (widths.maxOrNull() ?: 0) - (widths.minOrNull() ?: 0)
                if (spread >= 2) ItemRank.IV else ItemRank.III
            }
            5 -> ItemRank.V
            6 -> ItemRank.VI
            7 -> ItemRank.VII
            8 -> ItemRank.VIII
            else -> ItemRank.UNKNOWN
        }
    }

    /** OCR, при неудаче — визуальный разбор пластины. */
    fun read(badge: ArgbImage, ocrText: String): ItemRank {
        // Оранжевая пластина древних предметов целиком темнее порога [preprocessForOcr].
        val orange = readOrangePlate(badge)
        if (orange != ItemRank.UNKNOWN) return orange
        val fromOcr = parseOcr(ocrText)
        if (fromOcr != ItemRank.UNKNOWN) return fromOcr
        return readVisual(badge)
    }

    private fun isOrange(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return r >= 160 && g in 75..150 && b <= 115 && r - b >= 90 && r - g >= 50
    }

    /**
     * Тир IV–VIII на оранжевой пластине древнего предмета: глифы делятся по пустым
     * столбцам, широкая «V» и узкие «I» рядом. Пластина занимает известную долю
     * угла иконки, поэтому её ищем окном этого размера: золотой фон легендарной
     * иконки иначе сливается с краями.
     */
    fun readOrangePlate(badge: ArgbImage): ItemRank {
        val w = badge.width
        val h = badge.height
        if (w < 24 || h < 20) return ItemRank.UNKNOWN
        val orange = BooleanArray(w * h) { isOrange(badge.pixels[it]) }
        val plateW = Math.round(w * 0.68f)
        val plateH = Math.round(h * 0.52f)
        val area = plateW * plateH
        if (orange.count { it } < area * 0.55f) return ItemRank.UNKNOWN

        val stride = w + 1
        val sum = IntArray(stride * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                if (orange[y * w + x]) row++
                sum[(y + 1) * stride + x + 1] = sum[y * stride + x + 1] + row
            }
        }
        fun count(x: Int, y: Int, cw: Int, ch: Int) =
            sum[(y + ch) * stride + x + cw] - sum[y * stride + x + cw] -
                sum[(y + ch) * stride + x] + sum[y * stride + x]

        var best = -1
        var x0 = 0
        var y0 = 0
        for (y in 0..minOf(h - plateH, (h * 0.3f).toInt())) {
            for (x in 0..minOf(w - plateW, (w * 0.3f).toInt())) {
                val c = count(x, y, plateW, plateH)
                if (c > best) {
                    best = c
                    x0 = x
                    y0 = y
                }
            }
        }
        if (best < area * 0.55f) return ItemRank.UNKNOWN
        val edgeY = maxOf(1, (plateH * 0.12f).toInt()) + 1
        val edgeX = maxOf(2, (plateW * 0.1f).toInt())
        val sides = listOf(
            count(x0, y0, plateW, edgeY).toFloat() / (plateW * edgeY),
            count(x0, y0, edgeX, plateH).toFloat() / (edgeX * plateH),
            count(x0 + plateW - edgeX, y0, edgeX, plateH).toFloat() / (edgeX * plateH),
        )
        if (sides.any { it < 0.45f }) return ItemRank.UNKNOWN

        fun red(x: Int, y: Int) = (badge.getPixel(x0 + x, y0 + y) shr 16) and 0xFF
        val reds = ArrayList<Int>()
        for (y in 0 until plateH) for (x in 0 until plateW) {
            if (orange[(y0 + y) * w + x0 + x]) reds += red(x, y)
        }
        reds.sort()
        val inkBelow = reds[reds.size / 2] * 0.67f

        val mx = maxOf(2, (plateW * 0.1f).toInt())
        val my = maxOf(2, (plateH * 0.14f).toInt())
        val innerX = mx until plateW - mx
        fun ink(x: Int, y: Int) = red(x, y) < inkBelow
        val inkRows = (my until plateH - my).filter { y -> innerX.count { ink(it, y) } >= maxOf(1, plateW / 30) }
        if (inkRows.isEmpty()) return ItemRank.UNKNOWN
        val glyphRows = inkRows.first()..inkRows.last()
        val glyphH = glyphRows.count()
        if (glyphH < plateH * 0.3f || glyphH > plateH * 0.75f) return ItemRank.UNKNOWN

        val runs = ArrayList<IntRange>()
        var start = -1
        for (x in innerX.first..innerX.last + 1) {
            val on = x <= innerX.last && glyphRows.count { ink(x, it) } >= maxOf(1, glyphH / 6)
            if (on && start < 0) start = x
            if (!on && start >= 0) {
                runs += start until x
                start = -1
            }
        }
        if (runs.isEmpty() || runs.size > 4) return ItemRank.UNKNOWN

        val glyphs = StringBuilder()
        for (run in runs) {
            val width = run.count()
            val covered = glyphRows.count { y -> run.any { ink(it, y) } }
            if (covered < glyphH * 0.7f) return ItemRank.UNKNOWN
            if (width >= glyphH * 0.5f) {
                fun span(y: Int): Int {
                    val xs = run.filter { ink(it, y) }
                    return if (xs.isEmpty()) 0 else xs.last() - xs.first() + 1
                }
                val upper = span(glyphRows.first + glyphH / 5)
                val lower = span(glyphRows.last - glyphH / 6)
                if (width > glyphH * 1.2f || lower >= upper) return ItemRank.UNKNOWN
                glyphs.append('V')
            } else {
                glyphs.append('I')
            }
        }
        val roman = glyphs.toString()
        return if (roman in setOf("IV", "V", "VI", "VII", "VIII")) ItemRank.parse(roman) else ItemRank.UNKNOWN
    }

    fun looksLikeIiiJunk(raw: String): Boolean = OcrTextNormalizer.looksLikeIiiJunk(raw)

    private data class Plate(val x0: Int, val y0: Int, val x1: Int, val y1: Int)

    private fun findPlate(badge: ArgbImage): Plate? {
        val w = badge.width
        val h = badge.height
        if (w < 8 || h < 8) return null
        val light = ArrayList<Pair<Int, Int>>()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val p = badge.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val avg = (r + g + b) / 3
                val sat = maxOf(r, g, b) - minOf(r, g, b)
                // Светлая почти-нейтральная пластина; синюю рамку редкости отсекаем.
                if (avg >= 190 && sat <= 35 && b - r < 25) {
                    light += x to y
                }
            }
        }
        if (light.size < 25) return null

        val visited = HashSet<Pair<Int, Int>>()
        var best: Plate? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (seed in light) {
            if (seed in visited) continue
            val cells = ArrayList<Pair<Int, Int>>()
            val q = ArrayDeque<Pair<Int, Int>>()
            q.add(seed)
            visited += seed
            while (q.isNotEmpty()) {
                val (cx, cy) = q.removeFirst()
                cells += cx to cy
                for ((nx, ny) in listOf(
                    cx + 1 to cy, cx - 1 to cy, cx to cy + 1, cx to cy - 1,
                )) {
                    if (nx !in 0 until w || ny !in 0 until h) continue
                    val n = nx to ny
                    if (n in visited) continue
                    val p = badge.getPixel(nx, ny)
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val avg = (r + g + b) / 3
                    val sat = maxOf(r, g, b) - minOf(r, g, b)
                    if (avg >= 190 && sat <= 35 && b - r < 25) {
                        visited += n
                        q.add(n)
                    }
                }
            }
            if (cells.size < 25) continue
            val xs = cells.map { it.first }
            val ys = cells.map { it.second }
            val x0 = xs.minOrNull()!!
            val x1 = xs.maxOrNull()!!
            val y0 = ys.minOrNull()!!
            val y1 = ys.maxOrNull()!!
            val ww = x1 - x0 + 1
            val hh = y1 - y0 + 1
            val area = ww * hh
            val fill = cells.size.toDouble() / area
            if (ww > w * 0.85 || hh > h * 0.85) continue
            if (ww < 8 || hh < 8 || fill < 0.55) continue
            if (hh > ww * 1.2) continue
            val score = fill * 100.0 - (x0 + y0) * 0.5 - kotlin.math.abs(hh - 18)
            if (score > bestScore) {
                bestScore = score
                best = Plate(x0, y0, x1, y1)
            }
        }
        return best
    }
}
