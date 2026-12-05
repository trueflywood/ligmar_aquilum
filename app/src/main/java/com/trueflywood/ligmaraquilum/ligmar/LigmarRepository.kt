package com.trueflywood.ligmaraquilum.ligmar

import com.trueflywood.ligmaraquilum.AdvisorSettings
import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.CharacterRole
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.json.JSONObject

/**
 * Чтение доменных сущностей Ligmar Online из Aquilum.
 * Парсинг — детерминированный; факты только из заметок.
 */
class LigmarRepository(
    private val api: AquilumApi,
) {
    data class CharacterRef(
        val name: String,
        val notePath: String,
    )

    data class Result<T>(
        val value: T? = null,
        val error: String? = null,
        val rawOk: Boolean = error == null,
    )

    fun listCharacters(): Result<List<CharacterRef>> {
        val response = api.listNotes(folder = CHARACTERS_FOLDER, limit = 200)
        if (!response.ok) {
            return Result(error = response.error ?: "list_notes failed")
        }
        val paths = api.parseNotePaths(response)
            .filter { it.endsWith(".md", ignoreCase = true) }
            .sorted()
        val refs = paths.map { path ->
            CharacterRef(
                name = path.substringAfterLast('/').removeSuffix(".md"),
                notePath = path,
            )
        }
        return Result(value = refs)
    }

    fun loadCharacterCard(notePath: String): Result<CharacterCard> {
        val markdown = readMarkdown(notePath) ?: return Result(
            error = "Не удалось прочитать $notePath",
        )
        val name = notePath.substringAfterLast('/').removeSuffix(".md")
        return Result(
            value = CharacterCardParser.parse(
                markdown = markdown,
                notePath = notePath,
                fallbackName = name,
            ),
        )
    }

    fun loadCharacterCard(role: CharacterRole, contextPath: String? = null): Result<CharacterCard> {
        val path = contextPath
            ?.takeIf { it.isNotBlank() }
            ?: defaultCharacterPath(role)
        return loadCharacterCard(path)
    }

    fun loadStash(notePath: String? = null): Result<Stash> {
        val path = notePath?.takeIf { it.isNotBlank() } ?: DEFAULT_STASH_NOTE
        val markdown = readMarkdown(path) ?: return Result(
            error = "Не удалось прочитать $path",
        )
        return Result(value = StashParser.parse(markdown, path))
    }

    /** Узкое чтение заметки предмета/чертежа (лимит IPC 512 КБ). */
    fun readItemOrBlueprintNote(notePath: String, heading: String? = null): Result<String> {
        val markdown = readMarkdown(notePath, heading) ?: return Result(
            error = "Не удалось прочитать $notePath",
        )
        return Result(value = markdown)
    }

    private fun readMarkdown(notePath: String, heading: String? = null): String? {
        val response = api.readNote(note = notePath, heading = heading)
        if (!response.ok) return null
        return extractContent(response)
    }

    private fun extractContent(response: AquilumApi.Response): String? {
        when (val result = response.result) {
            is String -> return result
            is JSONObject -> {
                val content = result.optString("content")
                if (content.isNotBlank()) return content
                // batch: notes[]
                result.optJSONArray("notes")?.optJSONObject(0)?.optString("content")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { return it }
            }
        }
        // fallback: весь json result как текст не используем
        return null
    }

    companion object {
        const val LIGMAR_FOLDER = AquilumApi.LIGMAR_FOLDER
        const val CHARACTERS_FOLDER = "$LIGMAR_FOLDER/Персонажи"
        const val DEFAULT_STASH_NOTE = "$LIGMAR_FOLDER/Тайник.md"

        fun defaultCharacterPath(role: CharacterRole): String =
            "$CHARACTERS_FOLDER/${role.displayName}.md"

        fun stashPathFromSettings(context: android.content.Context): String =
            AdvisorSettings.stashNotePath(context).ifBlank { DEFAULT_STASH_NOTE }
    }
}
