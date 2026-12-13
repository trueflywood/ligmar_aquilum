package com.trueflywood.ligmaraquilum.ligmar.model

/**
 * Сопоставление требования «Класс» на предмете с ролью персонажа из карточки.
 * Только канонические классы Ligmar; без fuzzy substring по произвольным строкам.
 */
object LigmarClassMatcher {
    private val CANONICAL = listOf(
        "Воин",
        "Маг",
        "Убийца",
        "Лучник",
        "Жрец",
        "Страж",
    )

    private val BY_LOWER = CANONICAL.associateBy { it.lowercase() }

    /** Есть ли на предмете ограничение по классу (уже распарсенное или строка «Класс» в OCR). */
    fun hasClassRequirement(requirements: ParsedRequirements, rawOcrText: String): Boolean {
        if (requirements.classes.isNotEmpty()) return true
        return hasClassLineInRaw(rawOcrText)
    }

    fun hasClassLineInRaw(rawOcrText: String): Boolean =
        rawOcrText.lineSequence().any { line ->
            line.trim().startsWith("Класс", ignoreCase = true)
        }

    /**
     * Достаёт классы из сырого OCR, если основной проход парсера их пропустил.
     */
    fun recoverClassesFromRaw(rawOcrText: String): List<String> {
        if (rawOcrText.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        for (line in rawOcrText.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("Класс", ignoreCase = true)) continue
            out += parseClassLine(trimmed)
        }
        return out.toList()
    }

    fun parseClassLine(line: String): List<String> {
        val body = if (':' in line) {
            line.substringAfter(':').trim()
        } else {
            line.substringAfter(' ').trim()
        }.trimStart(':', ' ')
        return body.split(',', '/', '·')
            .map { it.trim().trimStart(':') }
            .mapNotNull { normalizeClassToken(it) }
    }

    /**
     * @param required Нормализованные классы предмета; пусто → подходит всем.
     */
    fun characterMatches(required: List<String>, card: CharacterCard): Boolean {
        val req = required.mapNotNull { normalizeClassToken(it) }.distinct()
        if (req.isEmpty()) return true
        val who = characterClass(card) ?: return false
        return who in req
    }

    fun characterClass(card: CharacterCard): String? {
        card.role?.trim()?.takeIf { it.isNotEmpty() }?.let { role ->
            normalizeClassToken(role)?.let { return it }
            val beforeParen = role.substringBefore('(').trim()
            normalizeClassToken(beforeParen)?.let { return it }
        }
        return normalizeClassToken(card.name)
    }

    fun normalizeClassToken(raw: String): String? {
        val token = raw.trim()
        if (token.isEmpty() || token.equals("класс", ignoreCase = true)) return null
        BY_LOWER[token.lowercase()]?.let { return it }
        for (canonical in CANONICAL) {
            val lower = canonical.lowercase()
            if (token.equals(canonical, ignoreCase = true)) return canonical
            // «Маг PvE» / «Маг·PvE» — только целое слово класса в начале.
            if (token.lowercase().startsWith(lower) &&
                (token.length == canonical.length ||
                    !token[canonical.length].isLetter())
            ) {
                return canonical
            }
        }
        return null
    }

    fun resolveRequirements(requirements: ParsedRequirements, rawOcrText: String): ParsedRequirements {
        if (requirements.classes.isNotEmpty()) return requirements
        val recovered = recoverClassesFromRaw(rawOcrText)
        if (recovered.isEmpty()) return requirements
        return requirements.copy(classes = recovered)
    }
}