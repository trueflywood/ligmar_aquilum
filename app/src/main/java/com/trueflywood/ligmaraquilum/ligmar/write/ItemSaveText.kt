package com.trueflywood.ligmaraquilum.ligmar.write

/** Тексты подтверждения и итога записи предмета в базу. */
object ItemSaveText {
    fun title(plan: ItemNoteWriter.Plan): String = when (plan.change) {
        is ItemNoteWriter.Change.Create -> "Создать заметку предмета?"
        is ItemNoteWriter.Change.AddRow -> "Добавить вариант предмета?"
    }

    fun message(plan: ItemNoteWriter.Plan): String = buildString {
        val variant = plan.variant
        when (val change = plan.change) {
            is ItemNoteWriter.Change.Create -> {
                appendLine("Такого предмета в базе нет. Будет создана новая заметка.")
            }
            is ItemNoteWriter.Change.AddRow -> {
                appendLine("Такой предмет уже есть в базе. Записано вариантов: ${change.existingCount}.")
                if (change.sameQuality.isEmpty()) {
                    appendLine("Качества «${variant.qualityLabel}» в заметке пока нет.")
                } else {
                    appendLine()
                    appendLine("Качество «${variant.qualityLabel}» уже записано с другими параметрами:")
                    change.sameQuality.take(MAX_SHOWN).forEach { params ->
                        appendLine("• ${params.ifBlank { "параметры не указаны" }}")
                    }
                    val hidden = change.sameQuality.size - MAX_SHOWN
                    if (hidden > 0) appendLine("…и ещё $hidden")
                }
                appendLine()
                appendLine("В таблицу «Варианты» будет добавлена новая строка.")
            }
        }
        appendLine()
        appendLine("Заметка: ${plan.path}")
        appendLine("Качество: ${variant.qualityLabel}")
        appendLine("Параметры: ${variant.parameters}")
        appendLine("Требования: ${variant.requirements.ifBlank { "не распознаны" }}")
        val icon = plan.icon.removePrefix("![[").removeSuffix("]]")
        if (plan.iconReused) {
            append("Иконка: $icon (как у других строк этого качества)")
        } else {
            append("Иконка: ссылка на $icon. Сам файл картинки Aquilum от приложений не принимает.")
        }
    }

    fun alreadySaved(path: String): String =
        "Предмет уже записан в базе: строка с таким же качеством и параметрами есть в $path."

    fun outcome(outcome: ItemNoteWriter.Outcome): String = when (outcome) {
        is ItemNoteWriter.Outcome.Failed -> outcome.message
        is ItemNoteWriter.Outcome.Saved -> {
            val head = if (outcome.created) {
                "Заметка создана: ${outcome.path}"
            } else {
                "Вариант добавлен: ${outcome.path}"
            }
            when (val sync = outcome.sync) {
                ItemNoteWriter.Sync.Done -> "$head\nСинхронизация Aquilum завершена."
                ItemNoteWriter.Sync.Unsupported -> head
                is ItemNoteWriter.Sync.Failed -> "$head\nСинхронизация Aquilum не выполнена: ${sync.reason}"
            }
        }
    }

    private const val MAX_SHOWN = 5
}
