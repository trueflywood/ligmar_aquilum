package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.AquilumApi
import org.json.JSONObject

/** PNG вырезанной иконки предмета. */
interface ItemImage {
    /**
     * На время [block] открывает Aquilum чтение файла иконки и передаёт ссылку на него
     * (на Android — `content://` URI с выданным правом чтения).
     */
    fun <T> share(block: (source: String) -> T): T
}

/**
 * Файл иконки в базе Aquilum через метод `import_image`.
 * Метод принимает путь к файлу или `content://` URI и возвращает путь от корня базы.
 * Существующий файл с тем же именем не перезаписывается и используется повторно.
 */
object ItemImageImport {
    const val METHOD = "import_image"

    const val MISSING_IMAGE =
        "Не удалось вырезать иконку предмета со скриншота, поэтому её нельзя сохранить в базу. " +
            "Сделайте скриншот, на котором карточка предмета видна целиком."

    /** Какой файл нужен для ссылки [link] в заметке. */
    data class Target(
        val link: String,
        val name: String,
        /** Папка от корня базы; null — папка вложений из настроек Aquilum. */
        val folder: String? = null,
        /** Ссылка взята из уже записанной строки и не меняется. */
        val reused: Boolean = false,
    )

    data class Stored(
        /** Путь файла от корня базы. */
        val path: String,
        /** false — файл уже лежал в базе и повторно не записывался. */
        val created: Boolean,
        /** Ссылка на этот файл для заметки. */
        val link: String,
    )

    sealed interface Result {
        data class Done(val stored: Stored) : Result
        data class Failed(val message: String) : Result
    }

    fun target(link: String): Target =
        Target(link = link, name = link.removePrefix("![[").removeSuffix("]]"))

    /**
     * Файл по ссылке из уже записанной строки. null — ссылка не на локальный PNG
     * или указывает на папку, которой нет от корня базы.
     */
    fun reusedTarget(link: String, folders: Collection<String>): Target? {
        val cell = link.trim()
        val raw = WIKI.matchEntire(cell)?.groupValues?.get(1)
            ?: MARKDOWN.matchEntire(cell)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            ?: return null
        val path = raw.trim()
        if (path.isEmpty() || path.any { it in FORBIDDEN || it.isISOControl() }) return null
        if (!path.endsWith(".png", ignoreCase = true)) return null
        val parts = path.split('/')
        if (parts.any { it.isBlank() || it != it.trim() || it == "." || it == ".." || it.startsWith("._") }) return null
        val name = parts.last()
        if (name.length <= ".png".length) return null
        val folder = parts.dropLast(1).joinToString("/").ifEmpty { null }
        if (folder != null && folder !in folders) return null
        return Target(link = link, name = name, folder = folder, reused = true)
    }

    fun store(
        target: Target,
        image: ItemImage,
        call: (String, JSONObject) -> AquilumApi.Response,
    ): Result {
        val response = try {
            image.share { source ->
                val arguments = JSONObject().put("name", target.name).put("path", source)
                target.folder?.let { arguments.put("folder", it) }
                call(METHOD, arguments)
            }
        } catch (e: Exception) {
            return failed(e.message ?: e.toString())
        }

        if (!response.ok) {
            val error = response.error?.trim().orEmpty().ifEmpty { "неизвестная ошибка" }
            // Кроп с другого скриншота отличается байтами, но иконка у качества одна.
            val existing = error.takeIf { it.startsWith(TAKEN) }?.removePrefix(TAKEN)?.trim()
            if (existing != null && existing.substringAfterLast('/') == target.name) {
                return done(target, existing, created = false)
            }
            if (error.contains("запрещено", ignoreCase = true)) {
                return Result.Failed(
                    "Aquilum запрещает приложениям менять заметки. Чтобы сохранять предметы, " +
                        "включите «Разрешить изменение заметок» в настройках Aquilum, раздел «Другие приложения».",
                )
            }
            return failed(error)
        }

        val result = response.result as? JSONObject
        val path = result?.optString("path").orEmpty().trim()
        if (result == null || path.isEmpty() || !result.has("created")) {
            return failed("Aquilum не вернул путь к сохранённому файлу")
        }
        return done(target, path, result.optBoolean("created"))
    }

    private fun done(target: Target, path: String, created: Boolean): Result {
        // Имя без папки — как в остальных заметках базы; Aquilum находит файл по имени.
        val name = path.substringAfterLast('/')
        val link = when {
            !target.reused -> "![[$name]]"
            name == target.name -> target.link
            else -> return failed("Aquilum вернул другой файл: $path")
        }
        return Result.Done(Stored(path, created, link))
    }

    private fun failed(reason: String) = Result.Failed(
        "Не удалось сохранить иконку в Aquilum: ${reason.trimEnd('.')}. Заметка не записана.",
    )

    private const val TAKEN = "В базе уже есть другой файл с таким именем:"
    private const val FORBIDDEN = "<>:\"\\|?*#%[]"
    private val WIKI = Regex("""!\[\[([^\]|\\]+)(?:\\?\|[^\]]*)?\]\]""")
    private val MARKDOWN = Regex("""!\[[^\]]*\]\((?:<([^>]+)>|([^)\s]+))\)""")
}
