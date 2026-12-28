package com.trueflywood.ligmaraquilum.ligmar.write

/** Несохранённые правки одной карточки. В базу ничего не пишет. */
class CharacterStatsDraft(val card: CharacterStatsWriter.Loaded.Card) {
    val original: Map<CharacterStat, Int> = card.fields.values
    private val current = LinkedHashMap(original)
    private val invalid = mutableSetOf<CharacterStat>()

    fun value(stat: CharacterStat): Int? = current[stat]

    /** Текущее значение плюс бонус от снаряжения. У уровня итога нет. В базу не пишется. */
    fun total(stat: CharacterStat): Int? {
        if (stat == CharacterStat.LEVEL || stat in invalid) return null
        return current[stat]?.plus(card.fields.gearBonus(stat))
    }

    fun step(stat: CharacterStat, delta: Int) {
        val now = current[stat] ?: return
        invalid -= stat
        current[stat] = stat.clamp(now + delta)
    }

    /** Ввод с клавиатуры. Пустое или недопустимое значение блокирует сохранение. */
    fun type(stat: CharacterStat, text: String) {
        if (stat !in current) return
        val parsed = text.trim().toIntOrNull()
        if (parsed == null || !(stat.accepts(parsed) || parsed == original[stat])) {
            invalid += stat
        } else {
            invalid -= stat
            current[stat] = parsed
        }
    }

    fun isInvalid(stat: CharacterStat): Boolean = stat in invalid

    fun reset() {
        current.clear()
        current.putAll(original)
        invalid.clear()
    }

    val values: Map<CharacterStat, Int> get() = current.toMap()
    val hasChanges: Boolean get() = current != original
    val hasInvalid: Boolean get() = invalid.isNotEmpty()
    val canSave: Boolean get() = hasChanges && !hasInvalid
}

/** Тексты подтверждения и итога записи характеристик. */
object CharacterStatsText {
    const val TITLE = "Изменить карточку персонажа?"

    fun message(plan: CharacterStatsWriter.Plan): String = buildString {
        appendLine(plan.character)
        appendLine("Заметка: ${plan.path}")
        appendLine()
        plan.changes.forEach { appendLine("${it.stat.label}: ${it.from} → ${it.to}") }
        appendLine()
        append("Изменятся только эти числа. Бонус от снаряжения и остальной текст карточки останутся прежними.")
    }

    fun outcome(outcome: CharacterStatsWriter.Outcome): String = when (outcome) {
        is CharacterStatsWriter.Outcome.Failed -> outcome.message
        is CharacterStatsWriter.Outcome.Saved -> {
            val head = "Характеристики записаны: ${outcome.path}"
            when (val sync = outcome.sync) {
                ItemNoteWriter.Sync.Done -> "$head\nСинхронизация Aquilum завершена."
                ItemNoteWriter.Sync.Unsupported -> head
                is ItemNoteWriter.Sync.Failed -> "$head\nСинхронизация Aquilum не выполнена: ${sync.reason}"
            }
        }
    }
}
