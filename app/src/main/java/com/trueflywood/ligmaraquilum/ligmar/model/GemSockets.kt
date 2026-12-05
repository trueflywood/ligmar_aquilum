package com.trueflywood.ligmaraquilum.ligmar.model

/**
 * Ячейки под камни.
 * В карточках пустые слоты часто помечены ◆ (см. план фазы 3).
 */
data class GemSockets(
    val total: Int,
    val empty: Int,
) {
    val filled: Int get() = (total - empty).coerceAtLeast(0)

    companion object {
        val NONE = GemSockets(total = 0, empty = 0)

        fun parse(raw: String?): GemSockets {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || text == "-" || text == "—") return NONE

            Regex("""(\d+)\s*/\s*(\d+)""").find(text)?.let { match ->
                val filled = match.groupValues[1].toInt()
                val total = match.groupValues[2].toInt()
                return GemSockets(total = total, empty = (total - filled).coerceAtLeast(0))
            }
            Regex("""(\d+)\s*пуст""", RegexOption.IGNORE_CASE).find(text)?.let { match ->
                val n = match.groupValues[1].toInt()
                return GemSockets(total = n, empty = n)
            }

            var empty = 0
            var filled = 0
            for (ch in text) {
                when (ch) {
                    '◆', '◇', '○', '◌', '□', '⬜' -> empty++
                    '●', '■', '◼', '★', '⬤', '♦' -> filled++
                }
            }
            val total = empty + filled
            return if (total == 0) NONE else GemSockets(total = total, empty = empty)
        }
    }
}
