package com.trueflywood.ligmaraquilum.ligmar.vision

/**
 * Постобработка сырого OCR: Latin lookalikes → кириллица + словарь игровых токенов.
 * JVM-дружелюбен (без Android API). Чинит типичный мусор ML Kit latin на русской UI.
 */
object OcrTextNormalizer {

    /** Классические Latin/Cyrillic confusables (без агрессивных n→п / b→ь). */
    private val CHAR_MAP = mapOf(
        'A' to 'А', 'a' to 'а',
        'B' to 'В',
        'C' to 'С', 'c' to 'с',
        'E' to 'Е', 'e' to 'е',
        'H' to 'Н',
        'K' to 'К', 'k' to 'к',
        'M' to 'М', 'm' to 'м',
        'O' to 'О', 'o' to 'о',
        'P' to 'Р', 'p' to 'р',
        'T' to 'Т',
        'X' to 'Х', 'x' to 'х',
        'Y' to 'У', 'y' to 'у',
        // частые OCR-глифы вместо кириллицы
        'Ļ' to 'ц', 'ļ' to 'ц',
        'Ł' to 'л', 'ł' to 'л',
        'Ý' to 'и', 'ý' to 'и',
        'Į' to 'л', 'į' to 'л',
    )

    /** Многосимвольные артефакты (в т.ч. inbox-ocr-bug / ML Kit latin). */
    private val PHRASE_FIXES = listOf(
        Regex("""(?i)aparo[ļĺlł]?e?h+noe""") to "драгоценное",
        Regex("""(?i)konb[lłļĺ]?[cс]?[oо]""") to "кольцо",
        Regex("""(?i)mo[lłļĺ]b""") to "мощь",
        Regex("""(?i)ip[eе][dn]m[eе][tт]a?""") to "предмета",
        Regex("""(?i)ipe[gq]m[eе][tт]""") to "предмет",
        Regex("""(?i)ypo[vb]e[nh][bь]?""") to "уровень",
        Regex("""(?i)3n[miи][vyу][eе]?[cс][kк][miиý]?""") to "эпический",
        Regex("""(?i)me[tт][kк][oо][cс][tт][bь]?""") to "меткость",
        Regex("""(?i)[jл][1il]?[oо][vb][kк][oо][cс][tт][bь]?""") to "ловкость",
        Regex("""(?i)[mn][hiи][tт][eе][ln]{1,2}[eе]?[kк][tт]""") to "интеллект",
        Regex("""(?i)\bm[iuи][rpр](?:\s*[:|]\s*[il1|]?)?""") to "мир",
        Regex("""(?i)[tт][rр][eе][bб][oо][vb][aа][nh][nm][aаи]?""") to "требования",
        Regex("""(?i)[mn][aа][rg]\.?""") to "маг.",
        Regex("""(?i)a[tт][aа][kк][aа]""") to "атака",
        Regex("""(?i)\b(?:lll|ill|iiı|ııı)\b""") to "III",
        Regex("""(?i)maney""") to "палец",
        Regex("""(?i)nale[uy]""") to "палец",
    )

    private val DICTIONARY = linkedSetOf(
        "предмет", "мощь", "мощь предмета", "уровень", "требования", "мир",
        "обычный", "обыкновенный", "необычный", "редкий", "эпический", "легендарный",
        "голова", "грудь", "ноги", "ступни", "руки", "пояс", "оружие", "палец",
        "шея", "плечи", "зелье", "щит",
        "мана", "здоровье", "защита", "уклонение", "сопротивление", "точность", "меткость",
        "сила", "ловкость", "интеллект", "скрытность", "живучесть", "заметность",
        "физическая атака", "магическая атака", "маг. атака", "атака",
        "скорость атаки", "восстановление маны", "восстановление здоровья",
        "надеть", "в тайник", "пустая ячейка",
        "драгоценное кольцо", "кольцо", "кастеты", "кинжалы", "посох", "плащ",
        "волшебный капюшон", "волшебные брюки", "волшебные перчатки", "волшебные башмаки",
        "волшебная мантия", "волшебная сумка", "тяжелый шлем", "тяжелая броня",
        "флакон здоровья", "флакон маны", "кулон сопротивления", "амулет уклонения",
        "подвеска защиты", "легкая броня", "легкие наручи", "легкие штаны", "легкий пояс",
        "легкие сапоги", "легкое наголовье", "металлическое кольцо", "стальные брюки",
        "тяжелые рукавицы", "тяжелые сапоги", "драгоценное",
    )

    fun normalize(raw: String): String {
        if (raw.isBlank()) return raw
        return raw.lines().joinToString("\n") { normalizeLine(it) }
    }

    fun normalizeLine(raw: String): String {
        var line = raw.trim()
        if (line.isEmpty()) return line

        for ((pattern, replacement) in PHRASE_FIXES) {
            line = pattern.replace(line, replacement)
        }
        line = mapConfusableChars(line)
        line = rewriteWithDictionary(line)
        return line.trim()
    }

    private fun mapConfusableChars(text: String): String {
        val out = StringBuilder(text.length)
        for (ch in text) {
            if (ch.isDigit() || ch in "+-–—[]().,:%/·| ") {
                out.append(ch)
                continue
            }
            out.append(CHAR_MAP[ch] ?: ch)
        }
        return out.toString()
    }

    private fun rewriteWithDictionary(line: String): String {
        // Не схлопывать «85 мощь предмета» в «мощь предмета» через fuzzy всей строки.
        val leadingNums = Regex("""^\d+\s*""").find(line)
        val core = if (leadingNums != null) line.substring(leadingNums.range.last + 1) else line
        val prefix = leadingNums?.value.orEmpty()
        matchDictionary(core, allowFuzzy = leadingNums == null)?.let {
            return prefix + restoreCasing(core, it)
        }
        if (leadingNums == null) {
            matchDictionary(line, allowFuzzy = true)?.let { return restoreCasing(line, it) }
        }

        val tokens = Regex("""[^\s\[\]()+:,./|—–\-]+|[\s\[\]()+:,./|—–\-]+""")
            .findAll(line)
            .map { it.value }
            .toList()
        if (tokens.isEmpty()) return line
        val rebuilt = StringBuilder()
        for (token in tokens) {
            if (token.isBlank() || token.all { !it.isLetter() }) {
                rebuilt.append(token)
                continue
            }
            rebuilt.append(matchDictionary(token, allowFuzzy = true) ?: token)
        }
        return matchMultiWord(rebuilt.toString())
    }

    private fun matchMultiWord(line: String): String {
        val words = line.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.size < 2) return line
        val out = words.toMutableList()
        var i = 0
        while (i < out.size) {
            var matched = false
            for (len in 3 downTo 2) {
                if (i + len > out.size) continue
                // Не трогаем окна, где первое «слово» — число (мощь/статы).
                if (out[i].all { it.isDigit() }) continue
                val phrase = out.subList(i, i + len).joinToString(" ")
                val hit = matchDictionary(phrase, allowFuzzy = true)
                if (hit != null) {
                    out[i] = hit
                    repeat(len - 1) { out.removeAt(i + 1) }
                    matched = true
                    break
                }
            }
            if (!matched) i++
        }
        return out.joinToString(" ")
    }

    private fun matchDictionary(raw: String, allowFuzzy: Boolean): String? {
        val folded = foldForMatch(raw)
        if (folded.length < 3) return null
        DICTIONARY.firstOrNull { foldForMatch(it) == folded }?.let { return restoreCasing(raw, it) }
        if (!allowFuzzy) return null
        // Не fuzzy-матчить строки с цифрами на чисто буквенный словарь.
        if (folded.any { it.isDigit() }) return null
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        val maxDist = when {
            folded.length <= 5 -> 1
            folded.length <= 10 -> 2
            else -> 3
        }
        for (word in DICTIONARY) {
            val wf = foldForMatch(word)
            if (kotlin.math.abs(wf.length - folded.length) > maxDist) continue
            val d = levenshtein(folded, wf)
            if (d < bestDist && d <= maxDist) {
                bestDist = d
                best = word
            }
        }
        return best?.let { restoreCasing(raw, it) }
    }

    /** Схлопывает lookalikes для сравнения. */
    fun foldForMatch(text: String): String {
        val mapped = mapConfusableChars(text).lowercase()
        return buildString(mapped.length) {
            for (ch in mapped) {
                when (ch) {
                    'ё' -> append('е')
                    'й' -> append('и')
                    else -> if (ch.isLetter() || ch.isDigit()) append(ch)
                }
            }
        }
    }

    private fun restoreCasing(original: String, canonical: String): String {
        val letters = original.filter { it.isLetter() }
        if (letters.isNotEmpty() && letters.all { it.isUpperCase() }) return canonical.uppercase()
        val firstLetter = original.firstOrNull { it.isLetter() }
        // OCR-мусор часто начинается с цифры/символа — для имён/лейблов даём заглавную.
        if (firstLetter == null || firstLetter.isUpperCase() || !original.first().isLetter()) {
            return canonical.replaceFirstChar { it.uppercaseChar() }
        }
        return canonical
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            for (j in prev.indices) prev[j] = cur[j]
        }
        return prev[b.length]
    }
}

/** Декоратор: нормализует выход любого [TextRecognizer]. */
class NormalizingTextRecognizer(
    private val inner: TextRecognizer,
) : TextRecognizer, AutoCloseable {
    override suspend fun recognize(image: ArgbImage): RecognitionResult {
        val raw = inner.recognize(image)
        val normalized = OcrTextNormalizer.normalize(raw.fullText)
        val lines = normalized.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return RecognitionResult(lines = lines, fullText = normalized)
    }

    override fun close() {
        when (inner) {
            is AutoCloseable -> inner.close()
            is MlKitTextRecognizer -> inner.close()
            is TessRussianTextRecognizer -> inner.close()
        }
    }
}
