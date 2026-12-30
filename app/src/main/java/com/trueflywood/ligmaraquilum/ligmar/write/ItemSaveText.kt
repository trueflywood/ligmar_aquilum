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
        val image = plan.noteImage
        when {
            image != null -> append(imagePlan(image))
            plan.iconReused -> append("Иконка: $icon (как у других строк этого качества)")
            !plan.hasIconColumn -> append("Иконка: в таблице «Варианты» нет колонки для изображения.")
            else -> append(
                "Иконка: ссылка на $icon. Эта версия Aquilum не принимает файлы картинок от приложений, " +
                    "поэтому в заметку попадёт только ссылка.",
            )
        }
    }

    fun imagePlan(image: ItemImageImport.Target): String = if (image.reused) {
        "Иконка: ${image.name} (как у других строк этого качества). " +
            "Если такого файла в базе нет, он будет сохранён со скриншота."
    } else {
        "Иконка: ${image.name}. Картинка со скриншота будет сохранена в базу. " +
            "Если такой файл уже есть, останется прежний."
    }

    fun imageOutcome(image: ItemImageImport.Stored): String = if (image.created) {
        "Иконка сохранена: ${image.path}"
    } else {
        "Иконка уже была в базе: ${image.path}"
    }

    fun alreadySaved(path: String): String =
        "Предмет уже записан в базе: строка с таким же качеством и параметрами есть в $path."

    fun outcome(outcome: ItemNoteWriter.Outcome): String = when (outcome) {
        is ItemNoteWriter.Outcome.Failed -> outcome.message
        is ItemNoteWriter.Outcome.Saved -> {
            val note = if (outcome.created) {
                "Заметка создана: ${outcome.path}"
            } else {
                "Вариант добавлен: ${outcome.path}"
            }
            val head = outcome.image?.let { "$note\n${imageOutcome(it)}" } ?: note
            when (val sync = outcome.sync) {
                ItemNoteWriter.Sync.Done -> "$head\nСинхронизация Aquilum завершена."
                ItemNoteWriter.Sync.Unsupported -> head
                is ItemNoteWriter.Sync.Failed -> "$head\nСинхронизация Aquilum не выполнена: ${sync.reason}"
            }
        }
    }

    private const val MAX_SHOWN = 5
}
