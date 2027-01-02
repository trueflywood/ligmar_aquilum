package com.trueflywood.ligmaraquilum.ligmar.inventory

/**
 * Повтор `export_image`, когда имя файла в базе не одно.
 * Путь берётся только из текста отказа; без путей повтор не делается.
 */
object InventoryImageRetry {
    const val PREFIX = "Несколько картинок с таким именем, укажите путь:"

    private val EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg")

    /** Пути из отказа Aquilum. Пустой список — путей в тексте нет, угадывать нечего. */
    fun paths(error: String): List<String> {
        val text = error.trim()
        val at = text.indexOf(PREFIX)
        if (at < 0) return emptyList()
        val tail = text.substring(at + PREFIX.length).trim()
        if (tail.isEmpty()) return emptyList()
        return tail.split(',')
            .map { it.trim() }
            .filter { localPath(it) }
            .distinct()
    }

    /**
     * Путь, ближайший к заметке: больше общих папок, затем меньше вложенность, затем меньшая строка.
     * null — в отказе нет пригодного пути.
     */
    fun closest(error: String, notePath: String): String? {
        val found = paths(error)
        if (found.isEmpty()) return null
        val near = folderOf(notePath)
        return found.minWithOrNull(
            compareByDescending<String> { closeness(it, near) }
                .thenBy { path -> path.count { it == '/' } }
                .thenBy { it.lowercase() },
        )
    }

    private fun folderOf(notePath: String): String {
        val path = notePath.trim().trim('/')
        val slash = path.lastIndexOf('/')
        return if (slash <= 0) "" else path.substring(0, slash)
    }

    private fun closeness(candidate: String, near: String): Int {
        val folder = candidate.substringBeforeLast('/', missingDelimiterValue = "")
        if (folder.isEmpty() || near.isEmpty()) return 0
        return folder.split('/').zip(near.split('/'))
            .takeWhile { (left, right) -> left.equals(right, ignoreCase = true) }
            .count()
    }

    private fun localPath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
            return false
        }
        if (path.any { it.isISOControl() || it in "<>:\"\\|?*" }) return false
        val parts = path.split('/')
        if (parts.any { it.isBlank() || it != it.trim() || it == "." || it == ".." || it.startsWith("._") }) {
            return false
        }
        val name = parts.last()
        val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext in EXTENSIONS && name.length > ext.length + 1
    }
}
