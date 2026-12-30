package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.ParsedItemEnricher
import com.trueflywood.ligmaraquilum.ligmar.advice.FlaskAdvisor
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewItems
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.write.ItemImage
import com.trueflywood.ligmaraquilum.ligmar.write.ItemImageImport
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteFormat
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteWriter
import org.json.JSONObject

/**
 * Добавление и перемещение экипировки в заметках Aquilum.
 * [load], [prepareMoves] и [prepareAdd] только читают базу.
 * Пишет только [commit], который UI вызывает после подтверждения плана.
 */
class InventoryWriter(
    private val transport: Transport,
    private val characterPaths: List<String>,
    private val stashPath: String = LigmarRepository.DEFAULT_STASH_NOTE,
    /** Иконка со скриншота для [prepareAdd]. */
    private val image: ItemImage? = null,
) {
    fun interface Transport {
        fun call(method: String, arguments: JSONObject): AquilumApi.Response
    }

    sealed interface Request {
        data class Moves(val moves: List<Move>) : Request
        data class Add(val item: ParsedItem, val target: String?, val placement: Placement) : Request
    }

    data class Plan(
        val request: Request,
        val steps: List<PlanStep>,
        val warnings: List<String>,
        /** Почему следующие выбранные пункты не вошли в план. */
        val stopped: String?,
        val scope: ReviewScope,
        val canSync: Boolean,
        /** Заметки, от которых зависит план, и их содержимое на момент подготовки. */
        val sources: Map<String, String>,
        /** Файл иконки нового варианта; кладётся в базу раньше заметок. */
        val image: ItemImageImport.Target? = null,
    )

    sealed interface Preparation {
        data class Ready(val plan: Plan) : Preparation
        data class Nothing(val message: String) : Preparation
        data class Refused(val message: String) : Preparation
    }

    data class Outcome(
        val ok: Boolean,
        val done: List<String>,
        val error: String? = null,
        val sync: ItemNoteWriter.Sync? = null,
        /** Была ли хотя бы одна попытка записи. */
        val touched: Boolean = false,
        val image: ItemImageImport.Stored? = null,
    )

    fun load(): InventorySnapshot {
        val w = world()
        val snap = w.planner.snapshot()
        val missing = w.unreadable.map { (path, why) ->
            val stash = path == stashPath
            InventoryOwner(path, if (stash) "Тайник" else InventoryPlanner.baseName(path), stash, problem = why)
        }
        return InventorySnapshot(snap.owners.filter { !it.stash } + missing.filter { !it.stash } +
            snap.owners.filter { it.stash } + missing.filter { it.stash })
    }

    fun prepareMoves(moves: List<Move>): Preparation = prepare(Request.Moves(moves))

    /** Первая команда, для которой план строится без отказа. Только читает базу. */
    fun firstPossible(moves: List<Move>): Move? {
        if (moves.isEmpty()) return null
        val w = world()
        return moves.firstOrNull { m ->
            val resolved = m.copy(item = m.item.copy(path = w.resolve(m.item.path)), target = m.target?.let(w::resolve))
            resolved.item.path !in w.unreadable && resolved.target !in w.unreadable && w.planner.possible(resolved)
        }
    }

    fun prepareAdd(item: ParsedItem, target: String?, placement: Placement = Placement.AUTO): Preparation =
        prepare(Request.Add(item, target, placement))

    /** [icon] подменяет ссылку на иконку нового варианта, если Aquilum сохранил файл под другим именем. */
    private fun prepare(request: Request, icon: String? = null): Preparation = try {
        val tools = tools()
        for (required in listOf("list_notes", "read_note", "update_note")) {
            if (required !in tools) refuse("Эта версия Aquilum не поддерживает метод $required.")
        }
        if ("findReplace" !in updateModes(tools.getValue("update_note"))) {
            refuse("Эта версия Aquilum не умеет точечно менять заметку.")
        }
        val w = world()
        val planner = w.planner
        val steps = ArrayList<PlanStep>()
        var stopped: String? = null
        var target: ItemImageImport.Target? = null
        when (request) {
            is Request.Moves -> {
                val moves = request.moves.map { m ->
                    m.copy(
                        item = m.item.copy(path = w.resolve(m.item.path)),
                        target = m.target?.let(w::resolve),
                    )
                }
                for (m in moves) {
                    w.unreadable[m.item.path]?.let { refuse(it) }
                    m.target?.let { w.unreadable[it] }?.let { refuse(it) }
                }
                stopped = planner.plan(moves)
            }
            is Request.Add -> {
                val to = request.target?.let(w::resolve)
                to?.let { w.unreadable[it] }?.let { refuse(it) }
                if (to == null) w.unreadable[stashPath]?.let { refuse(it) }
                val added = addItem(w, request, to, icon)
                added.step?.let { steps += it }
                target = added.image
            }
        }
        steps += planner.steps
        if (steps.isEmpty()) {
            Preparation.Nothing(stopped ?: "Вещь уже на нужном месте. Записывать нечего.")
        } else {
            val sources = LinkedHashMap<String, String>()
            for (write in steps.flatMap { it.writes }) {
                if (write.path !in sources && write.before != null) sources[write.path] = write.before
            }
            Preparation.Ready(
                Plan(request, steps, planner.warnings.distinct(), stopped, planner.scope(), "sync_now" in tools, sources, target),
            )
        }
    } catch (e: Refusal) {
        Preparation.Refused(e.message.orEmpty())
    } catch (e: FormatError) {
        Preparation.Refused(e.message.orEmpty())
    }

    private class Added(val step: PlanStep?, val image: ItemImageImport.Target?)

    private fun catalogWriter() = ItemNoteWriter({ m, a -> transport.call(m, a) }, image)

    private fun addItem(w: World, request: Request.Add, target: String?, icon: String?): Added {
        val item = request.item
        if (!isGear(item)) refuse("В инвентарь можно добавить только экипировку.")
        val catalogWriter = catalogWriter()
        val variant = ItemNoteFormat.variantOf(item)
        val path: String
        var catalogStep: PlanStep? = null
        var imageTarget: ItemImageImport.Target? = null
        val cells: ItemCells
        when (val prep = catalogWriter.prepare(item)) {
            is ItemNoteWriter.Preparation.Refused -> refuse(prep.message)
            is ItemNoteWriter.Preparation.Ready -> {
                val plan = prep.plan
                path = plan.path
                imageTarget = plan.image
                if (plan.image != null && image == null) refuse(ItemImageImport.MISSING_IMAGE)
                val link = icon ?: plan.icon
                fun linked(text: String) = if (link == plan.icon) text else text.replace(plan.icon, link)
                val name = InventoryPlanner.baseName(path)
                val req = plan.variant.requirements.ifBlank { InventoryFormat.EMPTY }
                cells = ItemCells(link, "[[$name]]", plan.variant.qualityLabel, plan.variant.parameters, req)
                catalogStep = when (val c = plan.change) {
                    is ItemNoteWriter.Change.Create -> PlanStep(
                        "Создать заметку предмета в каталоге: $path",
                        listOf(NoteWrite(path, null, linked(c.content), description = "Каталог")),
                    )
                    is ItemNoteWriter.Change.AddRow -> {
                        val before = readWhole(path).second
                        val at = before.indexOf(c.find)
                        if (at < 0) refuse("Заметка каталога изменилась: $path")
                        val replacement = c.find + linked(c.replacement.removePrefix(c.find))
                        val after = before.substring(0, at) + replacement + before.substring(at + c.find.length)
                        val same = if (c.sameQuality.isEmpty()) "" else
                            ". Такого качества уже есть другие варианты: ${c.sameQuality.size}"
                        PlanStep(
                            "Добавить вариант в каталог: $path$same",
                            listOf(NoteWrite(path, before, after, c.find, replacement, "Каталог")),
                        )
                    }
                }
            }
            is ItemNoteWriter.Preparation.AlreadySaved -> {
                path = prep.path
                val name = InventoryPlanner.baseName(path)
                val variants = InventoryFormat.variants(readWhole(path).second)
                val wanted = ItemNoteFormat.canonicalParameters(variant.parameters)
                val v = variants.firstOrNull {
                    ItemQuality.parse(InventoryFormat.plain(it.quality)) == variant.quality &&
                        ItemRank.parse(InventoryFormat.plain(it.quality)) == variant.tier &&
                        ItemNoteFormat.canonicalParameters(it.params) == wanted
                } ?: refuse("Не удалось найти записанный вариант в $path.")
                val icon = v.image.takeUnless { InventoryFormat.isEmpty(it) } ?: ItemNoteFormat.iconFor(name, variant)
                val req = v.requirements.takeUnless { InventoryFormat.isEmpty(it) }
                    ?: variant.requirements.ifBlank { InventoryFormat.EMPTY }
                cells = ItemCells(icon, "[[$name]]", v.quality, v.params, req, v.enchantOption)
            }
        }
        val slot = InventoryPlanner.catalogSlot(path)
        if (slot == null || slot !in ReviewItems.GEAR_SLOTS) refuse("Заметка каталога лежит не в папке слота экипировки: $path")
        w.planner.add(cells, slot, target, request.placement)
        return Added(catalogStep, imageTarget)
    }

    /** Вызывать только после явного подтверждения плана пользователем. */
    fun commit(confirmed: Plan): Outcome {
        val fresh = when (val again = prepare(confirmed.request)) {
            is Preparation.Ready -> again.plan
            is Preparation.Nothing -> return Outcome(false, emptyList(), again.message)
            is Preparation.Refused -> return Outcome(false, emptyList(), again.message)
        }
        if (fresh != confirmed) {
            return Outcome(false, emptyList(), "База Aquilum изменилась, пока было открыто подтверждение. Ничего не записано.")
        }
        var stored: ItemImageImport.Stored? = null
        var steps = confirmed.steps
        confirmed.image?.let { target ->
            val result = when (val r = catalogWriter().storeImage(target)) {
                is ItemImageImport.Result.Failed -> return Outcome(false, emptyList(), r.message)
                is ItemImageImport.Result.Done -> r.stored
            }
            stored = result
            if (result.link != target.link) {
                val again = prepare(confirmed.request, result.link)
                if (again !is Preparation.Ready || again.plan.sources != confirmed.sources) {
                    return Outcome(false, emptyList(), "База Aquilum изменилась во время записи.", touched = true, image = result)
                }
                steps = again.plan.steps
            }
        }
        val done = ArrayList<String>()
        var touched = false
        fun finish(error: String?): Outcome {
            val sync = when {
                !touched -> null
                !confirmed.canSync -> ItemNoteWriter.Sync.Unsupported
                else -> {
                    val reply = transport.call("sync_now", JSONObject().put("wait", true).put("timeoutSec", 30))
                    if (reply.ok) ItemNoteWriter.Sync.Done else ItemNoteWriter.Sync.Failed(reply.error ?: "неизвестная ошибка")
                }
            }
            return Outcome(error == null, done.toList(), error, sync, touched, stored)
        }
        for (step in steps) {
            for ((i, write) in step.writes.withIndex()) {
                val partial = if (i > 0) {
                    " Шаг выполнен частично: ${step.writes.take(i).joinToString(", ") { it.path }} уже изменён, " +
                        "${write.path} — нет. Вещь может оказаться в двух местах."
                } else ""
                try {
                    if (write.before != null && readWhole(write.path).second != write.before) {
                        return finish("Заметка ${write.path} изменилась во время записи.$partial")
                    }
                    touched = true
                    val response = if (write.before == null) {
                        transport.call(
                            "create_note",
                            JSONObject().put("path", write.path).put("content", write.after)
                                .put("open", false).put("versionName", VERSION_NAME),
                        )
                    } else {
                        transport.call(
                            "update_note",
                            JSONObject().put("note", write.path).put("mode", "findReplace")
                                .put("find", write.find).put("content", write.replacement)
                                .put("open", false).put("versionName", VERSION_NAME),
                        )
                    }
                    if (!response.ok) return finish(writeError(response.error) + partial)
                    if ((response.result as? JSONObject)?.optBoolean("changed", true) == false) {
                        return finish("Aquilum не изменил заметку ${write.path}.$partial")
                    }
                    val actual = readWhole(write.path).second
                    if (actual != write.after) {
                        return finish("После записи заметка ${write.path} отличается от ожидаемой. Проверьте её в Aquilum.$partial")
                    }
                    verify(write.path, actual)
                } catch (e: Refusal) {
                    return finish("${e.message}$partial")
                } catch (e: FormatError) {
                    return finish("Проверка ${write.path} не прошла: ${e.message}$partial")
                }
            }
            done += step.description
        }
        return finish(null)
    }

    private fun verify(path: String, content: String) {
        when {
            path.startsWith("${LigmarRepository.ITEMS_FOLDER}/") -> {
                if (InventoryFormat.variants(content).isEmpty()) throw FormatError("в заметке предмета нет вариантов.")
            }
            path == stashResolved -> InventoryFormat.stash(InventoryFormat.Doc(content))
            else -> {
                val c = InventoryFormat.character(InventoryFormat.Doc(content))
                if (c.capacityUsed != c.counted) throw FormatError("вместимость не совпадает с числом вещей.")
            }
        }
    }

    private var stashResolved: String? = null

    private inner class World(
        val planner: InventoryPlanner,
        val unreadable: Map<String, String>,
        val aliases: Map<String, String>,
    ) {
        fun resolve(path: String): String = aliases[path] ?: path
    }

    private fun world(): World {
        val configured = characterPaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val paths = configured.ifEmpty { listAll(LigmarRepository.CHARACTERS_FOLDER) }
        val unreadable = LinkedHashMap<String, String>()
        val aliases = HashMap<String, String>()
        fun read(path: String): Pair<String, String>? = try {
            readWhole(path).also { aliases[path] = it.first }
        } catch (e: Refusal) {
            unreadable[path] = e.message.orEmpty()
            null
        }
        val cards = paths.mapNotNull(::read).distinctBy { it.first }
        val stash = read(stashPath)
        stashResolved = stash?.first
        val catalogPaths = try {
            listAll(LigmarRepository.ITEMS_FOLDER)
        } catch (e: Refusal) {
            if (e.message.orEmpty().contains("Папка не найдена")) emptyList() else throw e
        }
        return World(InventoryPlanner(cards, stash, NoteCatalog(catalogPaths)), unreadable, aliases)
    }

    private inner class NoteCatalog(paths: List<String>) : Catalog {
        private val byName = paths.groupBy { ParsedItemEnricher.normalizeName(InventoryPlanner.baseName(it)).orEmpty() }
        private val cache = HashMap<String, List<InventoryFormat.Variant>>()

        override fun pathOf(name: String): String? {
            val found = byName[ParsedItemEnricher.normalizeName(name) ?: return null] ?: return null
            return found.firstOrNull { InventoryPlanner.catalogSlot(it) != null } ?: found.first()
        }

        override fun variants(name: String): List<InventoryFormat.Variant> {
            val path = pathOf(name) ?: return emptyList()
            return cache.getOrPut(path) { InventoryFormat.variants(readWhole(path).second) }
        }
    }

    private fun tools(): Map<String, JSONObject> {
        val array = read("list_tools", JSONObject()).optJSONArray("tools") ?: refuse("Aquilum не вернул список методов.")
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.associateBy { it.optString("name") }
    }

    private fun updateModes(tool: JSONObject): List<String> {
        val modes = tool.optJSONObject("inputSchema")?.optJSONObject("properties")?.optJSONObject("mode")
            ?.optJSONArray("enum") ?: return emptyList()
        return (0 until modes.length()).map { modes.optString(it) }
    }

    private fun listAll(folder: String): List<String> {
        val out = ArrayList<String>()
        var offset = 0
        while (true) {
            val page = read("list_notes", JSONObject().put("folder", folder).put("offset", offset).put("limit", 200))
            val array = page.optJSONArray("notes") ?: refuse("Aquilum не вернул список заметок.")
            for (i in 0 until array.length()) {
                val path = when (val v = array.opt(i)) {
                    is String -> v
                    is JSONObject -> v.optString("path")
                    else -> ""
                }
                if (path.endsWith(".md", ignoreCase = true)) out += path
            }
            if (page.isNull("nextOffset")) return out
            val next = page.optInt("nextOffset", -1)
            if (next <= offset || next > 20_000) refuse("Не удалось прочитать список заметок $folder.")
            offset = next
        }
    }

    private fun readWhole(path: String): Pair<String, String> {
        val content = StringBuilder()
        var resolved: String? = null
        var offset = 0
        while (true) {
            val page = read("read_note", JSONObject().put("note", resolved ?: path).put("offset", offset).put("limit", 20_000))
            val returned = page.optString("path")
            val expected = resolved ?: path.takeIf { it.endsWith(".md", ignoreCase = true) }
            if (returned.isBlank() || (expected != null && returned != expected)) {
                refuse("Aquilum вернул другую заметку вместо $path.")
            }
            resolved = returned
            content.append(page.optString("content"))
            if (!page.optBoolean("truncated", false)) return returned to content.toString()
            val next = page.optInt("nextOffset", -1)
            if (next <= offset || next > 400_000) refuse("Заметка слишком большая: $path")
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
            return "Aquilum запрещает приложениям менять заметки. Включите «Разрешить изменение заметок» в настройках Aquilum, раздел MCP."
        }
        return "Не удалось записать в Aquilum: $text."
    }

    companion object {
        private const val VERSION_NAME = "Ligmar Advisor"

        fun isGear(item: ParsedItem): Boolean {
            if (FlaskAdvisor.isFlask(item)) return false
            val name = item.name?.trim().orEmpty()
            if (name.isEmpty()) return false
            val lower = InventoryFormat.fold(name)
            if (lower.contains("флакон") || lower.contains("зель")) return false
            val label = Slot.parse(item.slotLabel)
            val slot = if (label != Slot.UNKNOWN && label != Slot.OTHER) label else item.slot
            if (slot == Slot.POTION || slot == Slot.SHIELD) return false
            if (slot == Slot.UNKNOWN || slot == Slot.OTHER) {
                return listOf("артефакт", "оберег", "сфер", "чертеж", "фрагмент").none { lower.contains(it) }
            }
            return ReviewItems.slotOf(name, slot) in ReviewItems.GEAR_SLOTS
        }

        fun needsSlot(item: ParsedItem): Boolean {
            val label = Slot.parse(item.slotLabel)
            val slot = if (label != Slot.UNKNOWN && label != Slot.OTHER) label else item.slot
            return slot == Slot.UNKNOWN || slot == Slot.OTHER
        }

        val gearSlots: List<Pair<Slot, String>> get() = ReviewItems.GEAR_SLOTS.map { it to ReviewItems.slotLabel(it) }
    }
}
