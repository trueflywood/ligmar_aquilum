package com.trueflywood.ligmaraquilum.ligmar.advice

/**
 * Сохранённый снимок базы для совета и экранов характеристик и инвентаря.
 * [notes] — сырой текст карточек и тайника на момент чтения.
 * Профили и выбранный герой сюда не входят: их берут из Настроек при расчёте.
 */
data class AdviceSnapshot(
    val characterPaths: List<String>,
    val stashPath: String,
    val context: AdviceContext,
    val notes: Map<String, String>,
) {
    fun matches(characterPaths: List<String>, stashPath: String): Boolean {
        if (this.stashPath != stashPath) return false
        val wanted = characterPaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        // Пустые пути в Настройках: последний прочитанный список персонажей остаётся снимком.
        if (wanted.isEmpty()) return true
        val saved = this.characterPaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return wanted == saved
    }
}
