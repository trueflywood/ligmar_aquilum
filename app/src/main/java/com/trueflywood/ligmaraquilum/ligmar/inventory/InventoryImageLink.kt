package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.parse.MarkdownTables

/**
 * Имя или путь файла из сырой ячейки «Изображение».
 * `InventoryFormat.plain` разворачивает `[[…]]`, поэтому для показа картинки нужна исходная ячейка.
 */
object InventoryImageLink {
    private val WIKI = Regex("""!\[\[([^\]|#]+)(?:\\?\|[^\]]*)?\]\]""")
    private val MARKDOWN = Regex("""!\[[^\]]*]\((?:<([^>]+)>|([^)\s]+))\)""")
    private val EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg")

    /**
     * Путь для `export_image`: имя файла из `![[имя.png]]` или путь от корня базы.
     * null — ссылки нет, ячейка пустая или это не локальная картинка.
     */
    fun path(cell: String): String? {
        val text = MarkdownTables.stripHtmlComments(cell).trim()
        if (text.isEmpty()) return null
        val raw = WIKI.find(text)?.groupValues?.get(1)?.trim()
            ?: MARKDOWN.find(text)?.let { match ->
                match.groupValues[1].ifEmpty { match.groupValues[2] }.trim()
            }
            ?: return null
        return sanitize(raw)
    }

    private fun sanitize(raw: String): String? {
        val path = raw.trim().trimStart('/')
        if (path.isEmpty()) return null
        if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
            return null
        }
        if (path.any { it.isISOControl() || it in "<>:\"\\|?*" }) return null
        val parts = path.split('/')
        if (parts.any { it.isBlank() || it != it.trim() || it == "." || it == ".." || it.startsWith("._") }) {
            return null
        }
        val name = parts.last()
        val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        if (ext !in EXTENSIONS || name.length <= ext.length + 1) return null
        return path
    }
}
