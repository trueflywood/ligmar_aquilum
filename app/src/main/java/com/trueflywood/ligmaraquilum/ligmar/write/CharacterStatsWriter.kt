package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.CharacterRole
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import org.json.JSONObject

/**
 * Чтение и правка уровня и характеристик в карточках персонажей Aquilum.
 * [load] и [prepare] только читают базу. Пишет только [commit], который UI вызывает после подтверждения.
 */
class CharacterStatsWriter(private val transport: Transport) {
    fun interface Transport {
        fun call(method: String, arguments: JSONObject): AquilumApi.Response
    }

    sealed interface Loaded {
        data class Card(val path: String, val fields: CharacterStatsFormat.Fields) : Loaded
        data class Unavailable(val message: String) : Loaded
    }

    sealed interface Preparation {
        data class Ready(val plan: Plan) : Preparation
        data class Refused(val message: String, val stale: Boolean = false) : Preparation
    }

    data class Change(val stat: CharacterStat, val from: Int, val to: Int)

    data class Plan(
        val character: String,
        val path: String,
        val original: Map<CharacterStat, Int>,
        val changes: List<Change>,
        val find: String,
        val replacement: String,
        val canSync: Boolean,
    )

    sealed interface Outcome {
        data class Saved(val path: String, val sync: ItemNoteWriter.Sync) : Outcome
        data class Failed(val message: String, val stale: Boolean = false) : Outcome
    }

    private class Refusal(message: String, val stale: Boolean = false) : Exception(message)

    /**
     * Те же карточки, что читает совет: выбранные в Настройках,
     * а если ни одна не выбрана — заметки из `Ligmar Online/Персонажи/`.
     */
    fun load(configured: Map<CharacterRole, String>): Map<CharacterRole, Loaded> {
        val anyConfigured = configured.values.any { it.isNotBlank() }
        val folder = if (anyConfigured) {
            emptyList()
        } else {
            try {
                listFolder(LigmarRepository.CHARACTERS_FOLDER)
            } catch (refusal: Refusal) {
                return CharacterRole.entries.associateWith { Loaded.Unavailable(refusal.message.orEmpty()) }
            }
        }
        return CharacterRole.entries.associateWith { role ->
            val path = if (anyConfigured) {
                configured[role]?.trim().orEmpty().ifEmpty {
                    return@associateWith Loaded.Unavailable(
                        "Для персонажа «${role.displayName}» не выбрана карточка. Выберите её в Настройках.",
                    )
                }
            } else {
                val matches = folder.filter {
                    LigmarClassMatcher.normalizeClassToken(baseName(it)) == role.displayName
                }
                when (matches.size) {
                    1 -> matches.single()
                    0 -> return@associateWith Loaded.Unavailable(
                        "Карточка «${role.displayName}» не найдена в «${LigmarRepository.CHARACTERS_FOLDER}». " +
                            "Выберите её в Настройках.",
                    )
                    else -> return@associateWith Loaded.Unavailable(
                        "Для «${role.displayName}» найдено несколько карточек. Выберите нужную в Настройках.",
                    )
                }
            }
            loadCard(path)
        }
    }

    fun loadCard(path: String): Loaded = try {
        val (resolved, content) = readWhole(path)
        when (val reading = CharacterStatsFormat.read(content, resolved)) {
            is CharacterStatsFormat.Reading.Ok -> Loaded.Card(resolved, reading.fields)
            is CharacterStatsFormat.Reading.Unsupported ->
                Loaded.Unavailable("${reading.reason} Карточку нельзя безопасно изменить: $resolved")
        }
    } catch (refusal: Refusal) {
        Loaded.Unavailable(refusal.message.orEmpty())
    }

    fun prepare(
        character: String,
        path: String,
        original: Map<CharacterStat, Int>,
        wanted: Map<CharacterStat, Int>,
    ): Preparation = try {
        Preparation.Ready(build(character, path, original, wanted))
    } catch (refusal: Refusal) {
        Preparation.Refused(refusal.message.orEmpty(), refusal.stale)
    }

    /** Вызывать только после явного подтверждения пользователя. */
    fun commit(confirmed: Plan): Outcome {
        val wanted = confirmed.changes.associate { it.stat to it.to }
        val fresh = when (val again = prepare(confirmed.character, confirmed.path, confirmed.original, wanted)) {
            is Preparation.Ready -> again.plan
            is Preparation.Refused -> return Outcome.Failed(again.message, again.stale)
        }
        if (fresh != confirmed) {
            return Outcome.Failed(
                "Карточка в Aquilum изменилась, пока было открыто подтверждение. Ничего не записано. " +
                    "Нажмите «Сохранить в базу» ещё раз.",
            )
        }
        val response = transport.call(
            "update_note",
            JSONObject()
                .put("note", confirmed.path)
                .put("mode", "findReplace")
                .put("find", confirmed.find)
                .put("content", confirmed.replacement)
                .put("open", false)
                .put("versionName", VERSION_NAME),
        )
        if (!response.ok) return Outcome.Failed(writeError(response.error))
        val result = response.result as? JSONObject
        if (result?.optBoolean("changed", true) == false) {
            return Outcome.Failed("Aquilum не изменил карточку.")
        }
        val sync = if (!confirmed.canSync) {
            ItemNoteWriter.Sync.Unsupported
        } else {
            val reply = transport.call(
                "sync_now",
                JSONObject().put("wait", true).put("timeoutSec", SYNC_TIMEOUT_SEC),
            )
            if (reply.ok) ItemNoteWriter.Sync.Done else ItemNoteWriter.Sync.Failed(reply.error ?: "неизвестная ошибка")
        }
        return Outcome.Saved(confirmed.path, sync)
    }

    private fun build(
        character: String,
        path: String,
        original: Map<CharacterStat, Int>,
        wanted: Map<CharacterStat, Int>,
    ): Plan {
        val changes = CharacterStat.entries.mapNotNull { stat ->
            val to = wanted[stat] ?: return@mapNotNull null
            val from = original[stat] ?: refuse("Поле «${stat.label}» нельзя изменить.")
            if (to == from) null else Change(stat, from, to)
        }
        if (changes.isEmpty()) refuse("Изменений нет.")

        val tools = tools()
        for (required in listOf("read_note", "update_note")) {
            if (required !in tools) refuse("Эта версия Aquilum не поддерживает метод $required.")
        }
        if ("findReplace" !in updateModes(tools.getValue("update_note"))) {
            refuse("Эта версия Aquilum не умеет точечно менять заметку.")
        }

        val (resolved, content) = readWhole(path)
        if (resolved != path) refuse("Aquilum вернул другую заметку вместо $path.")
        val current = when (val reading = CharacterStatsFormat.read(content, path)) {
            is CharacterStatsFormat.Reading.Ok -> reading.fields.values
            is CharacterStatsFormat.Reading.Unsupported -> refuse("${reading.reason} Карточка не изменена: $path")
        }
        if (current != original) {
            throw Refusal(
                "Значения в карточке Aquilum изменились после загрузки. Ничего не записано. " +
                    "Нажмите «Обновить из базы».",
                stale = true,
            )
        }
        val edit = when (val e = CharacterStatsFormat.edit(content, path, changes.associate { it.stat to it.to })) {
            is CharacterStatsFormat.Edit.Replace -> e
            is CharacterStatsFormat.Edit.Unsupported -> refuse("${e.reason} Карточка не изменена: $path")
        }
        return Plan(character, path, original, changes, edit.find, edit.replacement, "sync_now" in tools)
    }

    private fun tools(): Map<String, JSONObject> {
        val array = read("list_tools", JSONObject()).optJSONArray("tools")
            ?: refuse("Aquilum не вернул список методов.")
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
            .associateBy { it.optString("name") }
    }

    private fun updateModes(tool: JSONObject): List<String> {
        val modes = tool.optJSONObject("inputSchema")
            ?.optJSONObject("properties")
            ?.optJSONObject("mode")
            ?.optJSONArray("enum")
            ?: return emptyList()
        return (0 until modes.length()).map { modes.optString(it) }
    }

    private fun listFolder(folder: String): List<String> {
        val page = read("list_notes", JSONObject().put("folder", folder).put("offset", 0).put("limit", LIST_PAGE))
        val array = page.optJSONArray("notes") ?: refuse("Aquilum не вернул список заметок.")
        return (0 until array.length()).mapNotNull { i ->
            val path = when (val value = array.opt(i)) {
                is String -> value
                is JSONObject -> value.optString("path")
                else -> ""
            }
            path.takeIf { it.endsWith(".md", ignoreCase = true) }
        }
    }

    private fun readWhole(path: String): Pair<String, String> {
        val content = StringBuilder()
        var resolved: String? = null
        var offset = 0
        while (true) {
            val page = read(
                "read_note",
                JSONObject().put("note", resolved ?: path).put("offset", offset).put("limit", READ_PAGE),
            )
            val returned = page.optString("path")
            val expected = resolved ?: path.takeIf { it.endsWith(".md", ignoreCase = true) }
            if (returned.isBlank() || (expected != null && returned != expected)) {
                refuse("Aquilum вернул другую заметку вместо $path.")
            }
            resolved = returned
            content.append(page.optString("content"))
            if (!page.optBoolean("truncated", false)) return returned to content.toString()
            val next = page.optInt("nextOffset", -1)
            if (next <= offset || next > MAX_CHARS) refuse("Заметка слишком большая: $path")
            offset = next
        }
    }

    private fun read(method: String, arguments: JSONObject): JSONObject {
        val response = transport.call(method, arguments)
        if (!response.ok) refuse("Не удалось прочитать базу Aquilum: ${response.error ?: "неизвестная ошибка"}")
        return response.result as? JSONObject ?: refuse("Aquilum вернул неожиданный ответ на $method.")
    }

    private fun writeError(error: String?): String {
        val text = error ?: "неизвестная ошибка"
        if (text.contains("запрещено", ignoreCase = true)) {
            return "Aquilum запрещает приложениям менять заметки. Чтобы сохранять характеристики, " +
                "включите «Разрешить изменение заметок» в настройках Aquilum, раздел MCP."
        }
        return "Не удалось записать характеристики в Aquilum: $text"
    }

    private fun refuse(message: String): Nothing = throw Refusal(message)

    companion object {
        private const val VERSION_NAME = "Ligmar Advisor"
        private const val LIST_PAGE = 200
        private const val READ_PAGE = 20_000
        private const val MAX_CHARS = 400_000
        private const val SYNC_TIMEOUT_SEC = 30

        private fun baseName(path: String): String = path.substringAfterLast('/').dropLast(3)
    }
}
