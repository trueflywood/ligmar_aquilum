package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.ParsedItemEnricher
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import org.json.JSONObject

/**
 * Сохранение распознанного предмета в каталог `Ligmar Online/Предметы/`.
 * Экипировка: `Предметы/<слот>/<название>.md`. Зелье: корень `Предметы/<название>.md`.
 * [prepare] только читает базу. Пишет только [commit], который UI вызывает после подтверждения.
 * Перед заметкой [commit] кладёт в базу файл иконки [image], если Aquilum умеет `import_image`.
 */
class ItemNoteWriter(private val transport: Transport, private val image: ItemImage?) {
    constructor(transport: Transport) : this(transport, null)

    fun interface Transport {
        fun call(method: String, arguments: JSONObject): AquilumApi.Response
    }

    sealed interface Preparation {
        data class Ready(val plan: Plan) : Preparation
        data class AlreadySaved(val path: String) : Preparation
        data class Refused(val message: String) : Preparation
    }

    data class Plan(
        val item: ParsedItem,
        val vaultRoot: String,
        val path: String,
        val variant: ItemNoteFormat.Variant,
        val icon: String,
        val iconReused: Boolean,
        val change: Change,
        val canSync: Boolean,
        /** Файл иконки, который нужен для ссылки [icon]; null — файл не передаётся. */
        val image: ItemImageImport.Target? = null,
        /** false — в таблице «Варианты» нет колонки для иконки. */
        val hasIconColumn: Boolean = true,
    ) {
        /** Файл, который нужно положить в базу перед записью этой заметки. */
        val noteImage: ItemImageImport.Target? get() = image.takeIf { hasIconColumn }
    }

    sealed interface Change {
        data class Create(val content: String) : Change
        data class AddRow(
            val find: String,
            val replacement: String,
            val existingCount: Int,
            val sameQuality: List<String>,
        ) : Change
    }

    sealed interface Outcome {
        data class Saved(
            val path: String,
            val created: Boolean,
            val sync: Sync,
            val image: ItemImageImport.Stored? = null,
        ) : Outcome
        data class Failed(val message: String) : Outcome
    }

    sealed interface Sync {
        data object Done : Sync
        data object Unsupported : Sync
        data class Failed(val reason: String) : Sync
    }

    private class Refusal(message: String) : Exception(message)

    fun prepare(item: ParsedItem): Preparation = try {
        build(item)
    } catch (refusal: Refusal) {
        Preparation.Refused(refusal.message.orEmpty())
    }

    /** Вызывать только после явного подтверждения пользователя. */
    fun commit(confirmed: Plan): Outcome {
        val fresh = when (val again = prepare(confirmed.item)) {
            is Preparation.Ready -> again.plan
            is Preparation.AlreadySaved -> return Outcome.Failed(
                "Пока было открыто подтверждение, этот предмет уже записали в базу. Ничего не изменено.",
            )
            is Preparation.Refused -> return Outcome.Failed(again.message)
        }
        if (fresh != confirmed) {
            return Outcome.Failed(
                "База Aquilum изменилась, пока было открыто подтверждение. Ничего не записано. " +
                    "Нажмите «Сохранить в базу» ещё раз.",
            )
        }

        var stored: ItemImageImport.Stored? = null
        confirmed.noteImage?.let { target ->
            when (val result = storeImage(target)) {
                is ItemImageImport.Result.Failed -> return Outcome.Failed(result.message)
                is ItemImageImport.Result.Done -> stored = result.stored
            }
        }
        val link = stored?.link ?: confirmed.icon
        fun noteFailed(message: String): Outcome.Failed {
            val left = stored?.takeIf { it.created }
                ?.let { "\nИконка уже сохранена в базе: ${it.path}. При повторной записи она будет использована снова." }
            return Outcome.Failed(message + left.orEmpty())
        }

        val response = when (val change = confirmed.change.withIcon(confirmed.icon, link)) {
            is Change.Create -> transport.call(
                "create_note",
                JSONObject()
                    .put("path", confirmed.path)
                    .put("content", change.content)
                    .put("open", false)
                    .put("versionName", VERSION_NAME),
            )
            is Change.AddRow -> transport.call(
                "update_note",
                JSONObject()
                    .put("note", confirmed.path)
                    .put("mode", "findReplace")
                    .put("find", change.find)
                    .put("content", change.replacement)
                    .put("open", false)
                    .put("versionName", VERSION_NAME),
            )
        }
        if (!response.ok) return noteFailed(writeError(response.error))
        val result = response.result as? JSONObject
        if (confirmed.change is Change.AddRow && result?.optBoolean("changed", true) == false) {
            return noteFailed("Aquilum не изменил заметку.")
        }

        val sync = if (!confirmed.canSync) {
            Sync.Unsupported
        } else {
            val reply = transport.call(
                "sync_now",
                JSONObject().put("wait", true).put("timeoutSec", SYNC_TIMEOUT_SEC),
            )
            if (reply.ok) Sync.Done else Sync.Failed(reply.error ?: "неизвестная ошибка")
        }
        return Outcome.Saved(confirmed.path, confirmed.change is Change.Create, sync, stored)
    }

    /** Кладёт файл иконки в базу. Вызывать только после подтверждения пользователя. */
    internal fun storeImage(target: ItemImageImport.Target): ItemImageImport.Result {
        val source = image ?: return ItemImageImport.Result.Failed(ItemImageImport.MISSING_IMAGE)
        return ItemImageImport.store(target, source) { method, arguments -> transport.call(method, arguments) }
    }

    /** Меняет ссылку на иконку только в новом тексте. */
    private fun Change.withIcon(old: String, new: String): Change {
        if (old == new) return this
        return when (this) {
            is Change.Create -> copy(content = content.replace(old, new))
            is Change.AddRow -> copy(replacement = find + replacement.removePrefix(find).replace(old, new))
        }
    }

    private fun imageTarget(
        tools: Map<String, JSONObject>,
        icon: String,
        reused: Boolean,
        folders: List<String>,
        hasIconColumn: Boolean = true,
    ): ItemImageImport.Target? {
        if (ItemImageImport.METHOD !in tools) return null
        if (reused) return if (image == null) null else ItemImageImport.reusedTarget(icon, folders)
        if (image == null && hasIconColumn) refuse(ItemImageImport.MISSING_IMAGE)
        return ItemImageImport.target(icon)
    }

    private fun build(item: ParsedItem): Preparation {
        val name = fileName(item.name) ?: refuse("Не удалось распознать название предмета.")
        if (item.quality == ItemQuality.UNKNOWN || item.tier == ItemRank.UNKNOWN) {
            refuse("Не распознаны качество или уровень предмета.")
        }
        if (item.power == null && item.stats.isEmpty()) {
            refuse("Не распознаны параметры предмета.")
        }
        val variant = ItemNoteFormat.variantOf(item)
        if (variant.parameters.isBlank()) refuse("Не распознаны параметры предмета.")

        val tools = tools()
        for (required in listOf("list_folders", "list_notes", "read_note", "create_note", "update_note")) {
            if (required !in tools) refuse("Эта версия Aquilum не поддерживает метод $required.")
        }
        if ("findReplace" !in updateModes(tools.getValue("update_note"))) {
            refuse("Эта версия Aquilum не умеет точечно менять заметку.")
        }

        val folders = read("list_folders", JSONObject())
        val root = folders.optString("root")
        val folderArray = folders.optJSONArray("folders") ?: refuse("Aquilum не вернул список папок.")
        val prefix = "${LigmarRepository.ITEMS_FOLDER}/"
        val allFolders = (0 until folderArray.length()).map { folderArray.optString(it) }
        val slotFolders = allFolders
            .filter { it.startsWith(prefix) && !it.removePrefix(prefix).contains('/') }
            .map { it.removePrefix(prefix) }

        val notes = listAll(LigmarRepository.ITEMS_FOLDER)
        val wanted = ParsedItemEnricher.normalizeName(name)
        val sameName = notes.filter { ParsedItemEnricher.normalizeName(baseName(it)) == wanted }

        val slot = resolveSlot(item)
        val potionRoot = slot == Slot.POTION
        val folder = when {
            potionRoot -> ""
            slot == Slot.UNKNOWN || slot == Slot.OTHER -> {
                val only = sameName.singleOrNull()?.removePrefix(prefix)
                if (only == null || !only.contains('/')) refuse("Не удалось распознать слот предмета.")
                only.substringBefore('/')
            }
            else -> slotFolder(slot, item.slotLabel, slotFolders)
        }

        val inFolder = if (potionRoot) {
            sameName.filter { note ->
                val rest = note.removePrefix(prefix)
                rest.isNotEmpty() && !rest.contains('/')
            }
        } else {
            sameName.filter { it.startsWith("$prefix$folder/") }
        }
        if (inFolder.size > 1) {
            val place = if (potionRoot) LigmarRepository.ITEMS_FOLDER else folder
            refuse("В папке «$place» несколько заметок «$name».")
        }
        val existing = inFolder.singleOrNull()
        if (existing == null && sameName.isNotEmpty()) {
            refuse("Предмет с таким названием уже есть в другой папке: ${sameName.first()}.")
        }

        val canSync = "sync_now" in tools
        if (existing == null) {
            val icon = ItemNoteFormat.iconFor(name, variant)
            val path = if (potionRoot) "$prefix$name.md" else "$prefix$folder/$name.md"
            val noteSlot = if (potionRoot) SLOT_FOLDERS.getValue(Slot.POTION) else folder
            return Preparation.Ready(
                Plan(
                    item = item,
                    vaultRoot = root,
                    path = path,
                    variant = variant,
                    icon = icon,
                    iconReused = false,
                    change = Change.Create(ItemNoteFormat.newNote(name, noteSlot, variant)),
                    canSync = canSync,
                    image = imageTarget(tools, icon, reused = false, folders = allFolders),
                ),
            )
        }

        val content = readWhole(existing)
        return when (val insertion = ItemNoteFormat.insertVariant(content, baseName(existing), variant)) {
            ItemNoteFormat.Insertion.Duplicate -> Preparation.AlreadySaved(existing)
            is ItemNoteFormat.Insertion.Unsupported ->
                refuse("${insertion.reason} Заметка не изменена: $existing")
            is ItemNoteFormat.Insertion.Row -> Preparation.Ready(
                Plan(
                    item = item,
                    vaultRoot = root,
                    path = existing,
                    variant = variant,
                    icon = insertion.icon,
                    iconReused = insertion.iconReused,
                    change = Change.AddRow(
                        find = insertion.find,
                        replacement = insertion.replacement,
                        existingCount = insertion.existingCount,
                        sameQuality = insertion.sameQuality,
                    ),
                    canSync = canSync,
                    image = imageTarget(tools, insertion.icon, insertion.iconReused, allFolders, insertion.hasIconColumn),
                    hasIconColumn = insertion.hasIconColumn,
                ),
            )
        }
    }

    private fun resolveSlot(item: ParsedItem): Slot {
        val fromLabel = Slot.parse(item.slotLabel)
        val slot = if (fromLabel != Slot.UNKNOWN && fromLabel != Slot.OTHER) fromLabel else item.slot
        return if (slot == Slot.RING_2) Slot.RING else slot
    }

    private fun slotFolder(slot: Slot, label: String?, folders: List<String>): String {
        val canonical = SLOT_FOLDERS[slot] ?: slot.displayName
        for (candidate in listOfNotNull(label, canonical)) {
            val wanted = ParsedItemEnricher.normalizeName(candidate) ?: continue
            folders.firstOrNull { ParsedItemEnricher.normalizeName(it) == wanted }?.let { return it }
        }
        val aliases = folders.filter { Slot.parse(it) == slot }
        return when (aliases.size) {
            1 -> aliases.single()
            0 -> refuse("В базе нет папки «${LigmarRepository.ITEMS_FOLDER}/$canonical». Создайте её в Aquilum.")
            else -> refuse("В базе несколько подходящих папок слота: ${aliases.joinToString(", ")}.")
        }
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

    private fun listAll(folder: String): List<String> {
        val out = ArrayList<String>()
        var offset = 0
        while (true) {
            val page = read(
                "list_notes",
                JSONObject().put("folder", folder).put("offset", offset).put("limit", LIST_PAGE),
            )
            val array = page.optJSONArray("notes") ?: refuse("Aquilum не вернул список заметок.")
            for (i in 0 until array.length()) {
                val path = when (val value = array.opt(i)) {
                    is String -> value
                    is JSONObject -> value.optString("path")
                    else -> ""
                }
                if (path.startsWith("$folder/") && path.endsWith(".md", ignoreCase = true)) out += path
            }
            if (page.isNull("nextOffset")) return out
            val next = page.optInt("nextOffset", -1)
            if (next <= offset || next > MAX_NOTES) refuse("Не удалось прочитать список заметок предметов.")
            offset = next
        }
    }

    private fun readWhole(path: String): String {
        val content = StringBuilder()
        var offset = 0
        while (true) {
            val page = read(
                "read_note",
                JSONObject().put("note", path).put("offset", offset).put("limit", READ_PAGE),
            )
            if (page.optString("path") != path) refuse("Aquilum вернул другую заметку вместо $path.")
            content.append(page.optString("content"))
            if (!page.optBoolean("truncated", false)) return content.toString()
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
            return "Aquilum запрещает приложениям менять заметки. Чтобы сохранять предметы, " +
                "включите «Разрешить изменение заметок» в настройках Aquilum, раздел MCP."
        }
        return "Не удалось записать предмет в Aquilum: $text"
    }

    private fun refuse(message: String): Nothing = throw Refusal(message)

    companion object {
        private const val VERSION_NAME = "Ligmar Advisor"
        private const val LIST_PAGE = 200
        private const val READ_PAGE = 20_000
        private const val MAX_NOTES = 20_000
        private const val MAX_CHARS = 400_000
        private const val SYNC_TIMEOUT_SEC = 30

        private val SLOT_FOLDERS = mapOf(
            Slot.HELMET to "Голова",
            Slot.ARMOR to "Грудь",
            Slot.PANTS to "Ноги",
            Slot.BOOTS to "Ступни",
            Slot.GLOVES to "Руки",
            Slot.WEAPON to "Оружие",
            Slot.SHIELD to "Щит",
            Slot.AMULET to "Шея",
            Slot.RING to "Палец",
            Slot.CLOAK to "Плечи",
            Slot.BELT to "Пояс",
            Slot.POTION to "Зелье",
        )

        private fun baseName(path: String): String = path.substringAfterLast('/').dropLast(3)

        internal fun fileName(raw: String?): String? {
            val cleaned = raw.orEmpty()
                .replace(Regex("""[\\/:*?"<>|\[\]#^\p{Cntrl}]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim(' ', '.')
            return cleaned.takeIf { it.any(Char::isLetterOrDigit) }
        }

        /**
         * Для записи берём только распознанное со скрина. Из совпавшей заметки —
         * лишь каноническое написание названия, и только при точном совпадении.
         */
        fun writableItem(recognized: ParsedItem, enriched: ParsedItem): ParsedItem {
            val path = enriched.aquilumNotePath ?: return recognized
            if (!path.startsWith("${LigmarRepository.ITEMS_FOLDER}/") || !path.endsWith(".md")) return recognized
            val base = baseName(path)
            val name = ParsedItemEnricher.normalizeName(recognized.name) ?: return recognized
            if (name != ParsedItemEnricher.normalizeName(base)) return recognized
            return recognized.copy(name = base, aquilumNotePath = path)
        }
    }
}
