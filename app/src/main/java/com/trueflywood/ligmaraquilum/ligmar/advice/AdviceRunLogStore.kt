package com.trueflywood.ligmaraquilum.ligmar.advice

import java.io.File

/** Последний лог совета на диске приложения — его отдаём через «Выгрузить лог совета». */
object AdviceRunLogStore {
    const val DIR_NAME = "advice-logs"
    const val FILE_NAME = "ligmar-advice-log.txt"

    fun file(root: File): File = File(File(root, DIR_NAME), FILE_NAME)

    fun write(root: File, text: String): File {
        val out = file(root)
        out.parentFile?.mkdirs()
        val icons = com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryIconLog.sectionOf(
            if (out.isFile) out.readText(Charsets.UTF_8) else null,
        )
        val body = com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryIconLog.stripSection(text).trimEnd()
        out.writeText(if (icons == null) "$body\n" else "$body\n\n${icons.trimEnd()}\n", Charsets.UTF_8)
        return out
    }

    /** Дописывает или заменяет раздел иконок, не стирая текст совета. */
    fun writeIconSection(root: File, section: String): File {
        val out = file(root)
        out.parentFile?.mkdirs()
        val current = if (out.isFile) out.readText(Charsets.UTF_8) else null
        out.writeText(
            com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryIconLog.replaceSection(current, section),
            Charsets.UTF_8,
        )
        return out
    }

    fun read(root: File): String? {
        val out = file(root)
        return if (out.isFile) out.readText(Charsets.UTF_8) else null
    }

    fun clear(root: File) {
        file(root).delete()
    }
}
