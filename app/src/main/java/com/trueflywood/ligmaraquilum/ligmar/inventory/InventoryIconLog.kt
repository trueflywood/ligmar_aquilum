package com.trueflywood.ligmaraquilum.ligmar.inventory

import java.time.Instant

/**
 * Ход загрузки одной иконки инвентаря. В лог не попадают байты картинки.
 */
data class InventoryIconTrace(
    val notePath: String,
    val place: String,
    val label: String,
    val cell: String,
    val file: String?,
    val exportCalled: Boolean,
    val fromCache: Boolean = false,
    val responseOk: Boolean? = null,
    val error: String? = null,
    val uri: String? = null,
    val streamOpened: Boolean? = null,
    val decoded: Boolean? = null,
    val firstError: String? = null,
    val retryPath: String? = null,
    val retryOk: Boolean? = null,
    val retryError: String? = null,
)

/** Текстовый раздел лога совета: почему иконка инвентаря показалась или нет. */
object InventoryIconLog {
    const val MARK = "======== иконки инвентаря ========"

    fun format(
        appVersion: String,
        workspace: String?,
        traces: List<InventoryIconTrace>,
        recordedAt: Instant = Instant.now(),
    ): String = buildString {
        appendLine(MARK)
        appendLine("время: $recordedAt")
        appendLine("версия: $appVersion")
        appendLine("workspace: ${workspace?.takeIf { it.isNotBlank() } ?: "текущая база"}")
        appendLine("записей: ${traces.size}")
        traces.forEachIndexed { index, trace ->
            appendLine()
            appendLine("[${index + 1}/${traces.size}] ${trace.place} · ${trace.label}")
            appendLine("  путь заметки: ${oneLine(trace.notePath)}")
            appendLine("  ячейка: ${oneLine(trace.cell).ifEmpty { "пусто" }}")
            appendLine("  файл: ${trace.file ?: "нет"}")
            appendLine("  вызов export_image: ${yesNo(trace.exportCalled)}${if (trace.fromCache) " (кэш)" else ""}")
            appendLine("  ответ: ${answer(trace)}")
            trace.retryPath?.let { path ->
                appendLine("  повтор export_image: ${oneLine(path)}")
                appendLine("  ответ повтора: ${retryAnswer(trace)}")
            }
            appendLine("  uri: ${trace.uri?.let(::oneLine) ?: "нет"}")
            appendLine("  поток: ${flag(trace.streamOpened)}")
            streamError(trace)?.let { appendLine("  ошибка потока: $it") }
            appendLine("  картинка: ${flag(trace.decoded)}")
        }
    }.trimEnd() + "\n"

    fun replaceSection(existing: String?, section: String): String {
        val head = stripSection(existing.orEmpty()).trimEnd()
        val body = section.trimEnd() + "\n"
        return if (head.isEmpty()) body else "$head\n\n$body"
    }

    fun stripSection(text: String): String {
        val at = text.indexOf(MARK)
        return if (at < 0) text else text.substring(0, at)
    }

    fun sectionOf(text: String?): String? {
        if (text.isNullOrEmpty()) return null
        val at = text.indexOf(MARK)
        return if (at < 0) null else text.substring(at)
    }

    private fun answer(trace: InventoryIconTrace): String {
        val first = trace.firstError?.takeIf { it.isNotBlank() }
        if (first != null) {
            return if (!trace.exportCalled && trace.fromCache) oneLine(first) else "ошибка: ${oneLine(first)}"
        }
        return when {
            !trace.exportCalled && trace.file == null ->
                trace.error?.let { "ошибка: ${oneLine(it)}" } ?: "нет"
            !trace.exportCalled && trace.fromCache -> if (trace.decoded == true) "ok" else oneLine(trace.error ?: "кэш без картинки")
            trace.responseOk == true -> "ok"
            !trace.error.isNullOrBlank() -> "ошибка: ${oneLine(trace.error)}"
            trace.exportCalled -> "ошибка: пустой ответ"
            else -> "нет"
        }
    }

    private fun retryAnswer(trace: InventoryIconTrace): String = when {
        trace.retryOk == true -> "ok"
        !trace.retryError.isNullOrBlank() -> "ошибка: ${oneLine(trace.retryError)}"
        else -> "ошибка: пустой ответ"
    }

    /** Ошибка открытия `content://` уже лежит в [InventoryIconTrace.error]; при ответе ok её надо показать отдельно. */
    private fun streamError(trace: InventoryIconTrace): String? {
        if (trace.streamOpened != false) return null
        val error = trace.error?.takeIf { it.isNotBlank() } ?: return null
        return oneLine(error)
    }

    private fun flag(value: Boolean?): String = when (value) {
        true -> "да"
        false -> "нет"
        null -> "нет"
    }

    private fun yesNo(value: Boolean) = if (value) "да" else "нет"

    private fun oneLine(text: String): String =
        text.replace('\n', ' ').replace('\r', ' ').trim().let { if (it.length <= 500) it else it.take(500) + "…" }
}
