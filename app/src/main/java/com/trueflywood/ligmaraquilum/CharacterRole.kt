package com.trueflywood.ligmaraquilum

/** Фиксированные роли Ligmar Online (до 6). */
enum class CharacterRole(
    val id: String,
    val displayName: String,
) {
    MAGE("mag", "Маг"),
    WARRIOR("warrior", "Воин"),
    ASSASSIN("assassin", "Убийца"),
    ARCHER("archer", "Лучник"),
    PRIEST("priest", "Жрец"),
    GUARDIAN("guardian", "Страж");

    /** Запрос search_notes: «персонаж <тип>». */
    val searchQuery: String
        get() = "персонаж ${displayName.lowercase()}"

    companion object {
        fun fromId(id: String?): CharacterRole? =
            entries.firstOrNull { it.id == id }

        fun fromIndex(index: Int): CharacterRole =
            entries[index.coerceIn(0, entries.lastIndex)]
    }
}
