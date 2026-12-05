package com.trueflywood.ligmaraquilum.ligmar.model

/** Качество предмета Ligmar (от слабого к сильному). */
enum class ItemQuality(val displayName: String, val rank: Int) {
    COMMON("Обычный", 0),
    UNCOMMON("Необычный", 1),
    RARE("Редкий", 2),
    EPIC("Эпический", 3),
    LEGENDARY("Легендарный", 4),
    SPECIAL("Особый", 5),
    UNKNOWN("?", -1);

    companion object {
        fun parse(raw: String?): ItemQuality {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return UNKNOWN
            val lower = text.lowercase()
            return entries.firstOrNull { quality ->
                quality != UNKNOWN && (
                    lower == quality.displayName.lowercase() ||
                        lower.startsWith(quality.displayName.lowercase()) ||
                        // усечённые формы в таблицах: «Эпик», «Легенд.»
                        when (quality) {
                            // «Обычный» (UI) и «Обыкновенный» (slug/expected)
                            COMMON -> (lower.startsWith("обыч") || lower.startsWith("обыкнов")) &&
                                !lower.startsWith("необыч")
                            UNCOMMON -> lower.startsWith("необыч")
                            RARE -> lower.startsWith("редк")
                            EPIC -> lower.startsWith("эпик")
                            LEGENDARY -> lower.startsWith("легенд")
                            SPECIAL -> lower.startsWith("особ")
                            UNKNOWN -> false
                        }
                    )
            } ?: UNKNOWN
        }
    }
}
