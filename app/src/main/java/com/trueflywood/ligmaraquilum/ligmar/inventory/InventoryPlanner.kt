package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewItems
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewRequirements
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsChangeAdvisor
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryFormat as F
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatLine
import com.trueflywood.ligmaraquilum.ligmar.model.Stats
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser

/** Каталог предметов для планирования. */
internal interface Catalog {
    /** Путь заметки каталога с таким названием. */
    fun pathOf(name: String): String?
    fun variants(name: String): List<F.Variant>
}

internal class Refusal(message: String) : Exception(message)

internal fun refuse(message: String): Nothing = throw Refusal(message)

/** Одна запись в заметку. */
data class NoteWrite(
    val path: String,
    val before: String?,
    val after: String,
    val find: String? = null,
    val replacement: String? = null,
    val description: String,
)

/** Атомарный шаг плана. */
data class PlanStep(val description: String, val writes: List<NoteWrite>)

internal class Instance(
    val id: Int,
    var cells: ItemCells,
    val slot: Slot?,
    var place: Place,
    var owner: String,
    var requirementsKnown: Boolean,
) {
    var raw: String? = null
    var moved = false
    var gone = false
    val label: String get() = cells.label
}

internal class HeroState(val path: String, val name: String, val original: String) {
    val parsed = F.character(F.Doc(original))
    val card: CharacterCard = CharacterCardParser.parse(original, path)
    val equipped = arrayOfNulls<Instance>(F.SLOTS.size)
    val backpack = ArrayList<Instance>()
    var bonus: Map<String, Int> = parsed.stats.mapValues { it.value.bonus }
    val initialBonus = bonus
    var content = original
    val used: Int get() = equipped.count { it != null } + backpack.size
    /** Расхождение комментария и строк учитывается в пользу осторожности. */
    val excess: Int = (parsed.capacityUsed - parsed.counted).coerceAtLeast(0)
    val load: Int get() = used + excess
    val full: Boolean get() = load >= F.CAPACITY
}

internal class StashState(val path: String, val original: String) {
    val parsed = F.stash(F.Doc(original))
    val items = ArrayList<Instance>()
    var content = original
}

/**
 * Строит план атомарных шагов на снимке заметок. Ничего не пишет в базу.
 */
internal class InventoryPlanner(
    characters: List<Pair<String, String>>,
    stash: Pair<String, String>?,
    private val catalog: Catalog,
) {
    private var nextId = 0
    val heroes = LinkedHashMap<String, HeroState>()
    val problems = LinkedHashMap<String, String>()
    val stash: StashState?
    val stashPath = stash?.first
    val steps = ArrayList<PlanStep>()
    val warnings = ArrayList<String>()
    val slots = LinkedHashSet<Slot>()
    private val all = HashMap<Int, Instance>()

    init {
        for ((path, content) in characters) {
            val hero = try {
                HeroState(path, baseName(path), content)
            } catch (e: FormatError) {
                problems[path] = e.message.orEmpty()
                continue
            }
            hero.parsed.equipped.rows.forEachIndexed { i, r ->
                val cells = F.equippedItem(r) ?: return@forEachIndexed
                val slot = ReviewItems.GEAR_SLOTS.getOrNull(i)
                val gear = slot?.takeIf { gearSlot(cells.name, it) != null }
                hero.equipped[i] = instance(cells, gear, Place.EQUIPPED, path, false).also { it.raw = r.raw }
            }
            for (r in hero.parsed.backpack.rows) {
                val cells = F.backpackItem(r) ?: continue
                hero.backpack += instance(cells, gearSlot(cells.name), Place.BACKPACK, path, true).also { it.raw = r.raw }
            }
            heroes[path] = hero
        }
        this.stash = stash?.let { (path, content) ->
            try {
                StashState(path, content).also { s ->
                    for (r in s.parsed.rows) {
                        val cells = F.stashItem(r) ?: continue
                        s.items += instance(cells, gearSlot(cells.name), Place.STASH, path, true).also { it.raw = r.raw }
                    }
                }
            } catch (e: FormatError) {
                problems[path] = e.message.orEmpty()
                null
            }
        }
    }

    private fun instance(cells: ItemCells, slot: Slot?, place: Place, owner: String, known: Boolean): Instance =
        Instance(nextId++, cells, slot, place, owner, known).also { all[it.id] = it }

    private fun gearSlot(name: String, hint: Slot? = null): Slot? {
        val lower = F.fold(name)
        if (lower.contains("флакон") || lower.contains("зель") || lower.contains("камень")) return null
        val folder = catalog.pathOf(name)?.let(::catalogSlot)
        if (folder != null && folder !in ReviewItems.GEAR_SLOTS) return null
        val slot = ReviewItems.slotOf(name, hint ?: folder) ?: return null
        return slot.takeIf { it in ReviewItems.GEAR_SLOTS }
    }

    fun hero(path: String?): HeroState {
        if (path == null) refuse("Не выбран персонаж.")
        return heroes[path] ?: refuse(
            problems[path]?.let { "Карточку «${baseName(path)}» нельзя безопасно изменить. $it" }
                ?: "Карточка персонажа не найдена: $path",
        )
    }

    fun stashState(): StashState = stash ?: refuse(
        stashPath?.let { problems[it] }?.let { "Тайник нельзя безопасно изменить. $it" } ?: "Тайник не прочитан.",
    )

    private fun list(place: Place, path: String): List<Instance?> = when (place) {
        Place.EQUIPPED -> hero(path).equipped.toList()
        Place.BACKPACK -> hero(path).backpack
        Place.STASH -> stashState().items
    }

    fun ref(i: Instance, row: Int?): ItemRef = ItemRef(
        i.place, i.owner, i.cells.name, F.plain(i.cells.quality), F.plain(i.cells.params), row,
    )

    fun resolve(ref: ItemRef): Instance {
        val items = list(ref.place, ref.path)
        fun matches(i: Instance?) = i != null && ref(i, null).key == ref.key
        ref.row?.let { r ->
            val at = items.getOrNull(r)
            if (matches(at)) return at!!
            refuse("Вещь «${ref.name}» уже изменилась или перемещена. Обновите список.")
        }
        val found = items.filter(::matches).filterNotNull()
        if (found.isEmpty()) refuse("Вещь «${ref.name}» не найдена на прежнем месте. Обновите список.")
        // Полностью одинаковые строки неразличимы: берём первую.
        return found.first()
    }

    fun snapshot(): InventorySnapshot {
        val owners = ArrayList<InventoryOwner>()
        for (h in heroes.values) {
            val entries = ArrayList<InventoryEntry>()
            h.equipped.forEachIndexed { i, inst ->
                if (inst != null) entries += InventoryEntry(ref(inst, i), inst.cells, inst.slot, F.SLOTS[i])
            }
            h.backpack.forEachIndexed { i, inst -> entries += entry(inst, i) }
            owners += InventoryOwner(h.path, h.name, false, entries, h.parsed.capacityUsed)
        }
        for ((path, problem) in problems) {
            if (path != stashPath) owners += InventoryOwner(path, baseName(path), false, problem = problem)
        }
        stash?.let { s -> owners += InventoryOwner(s.path, "Тайник", true, s.items.mapIndexed { i, inst -> entry(inst, i) }, s.items.size) }
        if (stash == null && stashPath != null) {
            owners += InventoryOwner(stashPath, "Тайник", true, problem = problems[stashPath])
        }
        return InventorySnapshot(owners)
    }

    private fun entry(inst: Instance, i: Int) =
        InventoryEntry(ref(inst, i), inst.cells, inst.slot, inst.slot?.let { ReviewItems.slotLabel(it) }.orEmpty())

    /** Раскрывает команды по порядку. Возвращает причину остановки, если следующая команда невозможна. */
    fun plan(moves: List<Move>): String? {
        if (moves.isEmpty()) refuse("Не выбрано ни одного действия.")
        val ordered = moves.sortedBy { it.number ?: 0 }
        val resolved = ordered.map { m -> m to runCatching { resolve(m.item) } }
        val seen = HashSet<Int>()
        for ((index, pair) in resolved.withIndex()) {
            val (move, found) = pair
            val mark = checkpoint()
            try {
                val inst = found.getOrThrow()
                if (!seen.add(inst.id)) refuse("Вещь «${inst.label}» выбрана дважды.")
                if (inst.slot == null) refuse("«${inst.cells.name}» не экипировка: перемещения доступны только для экипировки.")
                if (move.afterReplacement) {
                    if (inst.place == Place.EQUIPPED && inst.owner == move.item.path) {
                        val next = move.replacement?.let { "«${InventoryText.label(it)}»" } ?: "замену"
                        refuse("Сначала наденьте $next: «${inst.label}» ещё надета. " +
                            "Этот совет действует после замены, когда вещь окажется в рюкзаке.")
                    }
                    if (inst.place != Place.BACKPACK || inst.owner != move.item.path || inst.gone) {
                        refuse("«${inst.label}» уже перемещена предыдущим действием.")
                    }
                } else if (inst.moved || inst.gone) {
                    refuse("«${inst.label}» уже перемещена предыдущим действием.")
                }
                expand(move, inst)
                slots += inst.slot
            } catch (e: Refusal) {
                mark.restore()
                val reason = e.message.orEmpty()
                if (index == 0 || steps.isEmpty()) refuse(reason)
                val prefix = move.number?.let { "Пункт $it" } ?: "Следующее действие"
                return "$prefix: не выполнено. $reason"
            }
        }
        return null
    }

    /** Можно ли выполнить команду сейчас. Состояние снимка не меняется. */
    fun possible(move: Move): Boolean {
        val mark = checkpoint()
        return try {
            plan(listOf(move))
            steps.isNotEmpty()
        } catch (e: Refusal) {
            false
        } catch (e: FormatError) {
            false
        } finally {
            mark.restore()
        }
    }

    private fun expand(move: Move, inst: Instance) {
        when (move.kind) {
            MoveKind.EQUIP -> {
                val b = hero(move.target ?: if (inst.place == Place.STASH) null else inst.owner)
                when (inst.place) {
                    Place.STASH -> {
                        checkEquip(b, inst)
                        take(inst, b)
                        equip(inst, b)
                    }
                    Place.BACKPACK -> {
                        if (inst.owner != b.path) refuse("«${inst.label}» у ${hero(inst.owner).name}: сначала передайте ${b.name}.")
                        equip(inst, b)
                    }
                    Place.EQUIPPED -> {
                        if (inst.owner != b.path) refuse("«${inst.label}» надета на ${hero(inst.owner).name}: сначала передайте ${b.name}.")
                        val at = b.equipped.indexOf(inst)
                        if (at != F.slotIndex(inst.slot!!)) {
                            unequip(inst)
                            equip(inst, b)
                        }
                    }
                }
            }
            MoveKind.UNEQUIP -> unequip(inst)
            MoveKind.STASH -> if (inst.place != Place.STASH) toStash(inst)
            MoveKind.TAKE -> {
                if (inst.place != Place.STASH) refuse("«${inst.label}» лежит не в тайнике.")
                take(inst, hero(move.target))
            }
            MoveKind.GIVE -> {
                val b = hero(move.target)
                if (inst.place != Place.STASH && inst.owner == b.path) refuse("«${inst.label}» уже у ${b.name}.")
                if (b.full) refuse(fullText(b))
                if (move.thenEquip) checkEquip(b, inst)
                if (inst.place == Place.EQUIPPED) unequip(inst)
                if (inst.place == Place.BACKPACK) toStash(inst)
                take(inst, b)
                if (move.thenEquip) equip(inst, b)
            }
            MoveKind.SELL -> {
                when (inst.place) {
                    Place.EQUIPPED -> unequip(inst)
                    Place.STASH -> take(inst, hero(move.target))
                    Place.BACKPACK -> Unit
                }
                sell(inst)
            }
        }
    }

    private fun fullText(h: HeroState) =
        "Инвентарь ${h.name} заполнен (${h.load}/${F.CAPACITY}). Сначала уберите вещь из рюкзака в тайник или продайте."

    private fun ensureRequirements(inst: Instance) {
        if (inst.requirementsKnown) return
        val v = F.variantFor(catalog.variants(inst.cells.name), inst.cells.quality, inst.cells.params)
        val req = v?.requirements?.takeUnless { F.isEmpty(it) }
        if (req == null) warnings += "Требования «${inst.label}» не найдены в каталоге: колонка «Требования» останется пустой."
        inst.cells = inst.cells.copy(
            requirements = req ?: F.EMPTY,
            enchantOption = v?.enchantOption?.takeUnless { F.isEmpty(it) } ?: inst.cells.enchantOption,
        )
        inst.requirementsKnown = true
    }

    private fun equipProblem(h: HeroState, inst: Instance): String? {
        val cells = if (inst.requirementsKnown) inst.cells.requirements else {
            F.variantFor(catalog.variants(inst.cells.name), inst.cells.quality, inst.cells.params)?.requirements ?: F.EMPTY
        }
        val card = h.card.copy(
            level = h.parsed.level,
            stats = Stats(F.STATS.map { s -> StatLine(s, h.parsed.stats.getValue(s).value, h.bonus[s] ?: 0) }),
        )
        return StatsChangeAdvisor.equipProblem(card, ReviewRequirements.parse(F.plain(cells)))
    }

    private fun checkEquip(h: HeroState, inst: Instance) {
        equipProblem(h, inst)?.let { refuse("${h.name} не может надеть «${inst.label}»: $it.") }
    }

    // Атомарные шаги

    private fun equip(inst: Instance, h: HeroState) {
        if (inst.place != Place.BACKPACK || inst.owner != h.path) refuse("Надеть можно только из своего рюкзака.")
        checkEquip(h, inst)
        val i = F.slotIndex(inst.slot!!)
        val old = h.equipped[i]
        if (old != null && old.slot == null) refuse("В слоте «${F.SLOTS[i]}» лежит не экипировка.")
        val at = h.backpack.indexOf(inst)
        h.backpack.removeAt(at)
        if (old != null) {
            ensureRequirements(old)
            place(old, Place.BACKPACK, h.path)
            h.backpack.add(at, old)
        }
        place(inst, Place.EQUIPPED, h.path)
        h.equipped[i] = inst
        val text = "${h.name}: надеть «${inst.label}» в слот «${F.SLOTS[i]}»" +
            (old?.let { ", «${it.label}» снять в рюкзак" } ?: "")
        step(text, heroWrite(h, gearChanged = true))
    }

    private fun unequip(inst: Instance) {
        if (inst.place != Place.EQUIPPED) refuse("«${inst.label}» не надета.")
        val h = hero(inst.owner)
        if (h.full) refuse(fullText(h))
        ensureRequirements(inst)
        val i = h.equipped.indexOf(inst)
        h.equipped[i] = null
        place(inst, Place.BACKPACK, h.path)
        h.backpack += inst
        step("${h.name}: снять «${inst.label}» из слота «${F.SLOTS[i]}» в рюкзак", heroWrite(h, gearChanged = true))
    }

    private fun toStash(inst: Instance) {
        if (inst.place == Place.STASH) refuse("«${inst.label}» уже в тайнике.")
        val h = hero(inst.owner)
        val s = stashState()
        ensureRequirements(inst)
        if (F.isEmpty(inst.cells.enchantOption)) {
            val known = F.variantFor(catalog.variants(inst.cells.name), inst.cells.quality, inst.cells.params)
                ?.enchantOption?.takeUnless { F.isEmpty(it) }
            inst.cells = inst.cells.copy(enchantOption = known ?: F.EMPTY)
        }
        val worn = inst.place == Place.EQUIPPED
        if (worn) h.equipped[h.equipped.indexOf(inst)] = null else h.backpack.remove(inst)
        place(inst, Place.STASH, s.path)
        s.items += inst
        val from = if (worn) "из надетого" else "из рюкзака"
        step("${h.name}: положить «${inst.label}» $from в тайник", stashWrite(s), heroWrite(h, gearChanged = worn))
    }

    private fun take(inst: Instance, h: HeroState) {
        if (inst.place != Place.STASH) refuse("«${inst.label}» лежит не в тайнике.")
        if (h.full) refuse(fullText(h))
        val s = stashState()
        s.items.remove(inst)
        place(inst, Place.BACKPACK, h.path)
        h.backpack += inst
        step("Достать «${inst.label}» из тайника в рюкзак ${h.name}", heroWrite(h, gearChanged = false), stashWrite(s))
    }

    private fun sell(inst: Instance) {
        if (inst.place != Place.BACKPACK) refuse("Продать можно только из рюкзака.")
        val h = hero(inst.owner)
        h.backpack.remove(inst)
        inst.gone = true
        inst.moved = true
        step("${h.name}: продать «${inst.label}» из рюкзака", heroWrite(h, gearChanged = false))
    }

    /** Размещение нового предмета. [target] == null — тайник. */
    fun add(cells: ItemCells, slot: Slot, target: String?, placement: Placement) {
        if (slot !in ReviewItems.GEAR_SLOTS) refuse("Добавлять можно только экипировку.")
        slots += slot
        if (target == null) {
            val s = stashState()
            val inst = instance(cells, slot, Place.STASH, s.path, true)
            s.items += inst
            step("Положить «${inst.label}» в тайник", stashWrite(s))
            return
        }
        val h = hero(target)
        if (h.full) refuse(fullText(h))
        val inst = instance(cells, slot, Place.BACKPACK, h.path, true)
        val i = F.slotIndex(slot)
        val old = h.equipped[i]
        var wear = placement == Placement.EQUIP || (placement == Placement.AUTO && old == null)
        if (wear) {
            equipProblem(h, inst)?.let {
                warnings += "${h.name} не может надеть «${inst.label}»: $it. Вещь будет положена в рюкзак."
                wear = false
            }
        }
        if (!wear) {
            h.backpack += inst
            step("${h.name}: положить «${inst.label}» в рюкзак", heroWrite(h, gearChanged = false))
            return
        }
        if (old != null) {
            if (old.slot == null) refuse("В слоте «${F.SLOTS[i]}» лежит не экипировка.")
            ensureRequirements(old)
            place(old, Place.BACKPACK, h.path)
            h.backpack += old
        }
        place(inst, Place.EQUIPPED, h.path)
        h.equipped[i] = inst
        step(
            "${h.name}: надеть «${inst.label}» в слот «${F.SLOTS[i]}»" + (old?.let { ", «${it.label}» снять в рюкзак" } ?: ""),
            heroWrite(h, gearChanged = true),
        )
    }

    private fun place(inst: Instance, to: Place, owner: String) {
        inst.place = to
        inst.owner = owner
        inst.raw = null
        inst.moved = true
    }

    private fun step(text: String, vararg writes: NoteWrite) {
        steps += PlanStep(text, writes.toList())
    }

    private fun heroWrite(h: HeroState, gearChanged: Boolean): NoteWrite {
        val doc = F.Doc(h.original)
        val p = h.parsed
        val notes = ArrayList<String>()
        if (gearChanged) {
            val sums = HashMap<String, Int>()
            for (inst in h.equipped) {
                if (inst == null) continue
                for ((s, n) in F.bonuses(inst.cells.params)) sums[s] = (sums[s] ?: 0) + n
            }
            val next = F.STATS.associateWith { sums[it] ?: 0 }
            for (s in F.STATS) {
                val was = h.bonus[s] ?: 0
                if (was != next[s]) notes += "бонус $s $was → ${next[s]}"
            }
            h.bonus = next
        }
        for (s in F.STATS) {
            val row = p.stats.getValue(s)
            val value = h.bonus.getValue(s)
            if (value != row.bonus) F.setBonus(doc, row.line, value)
        }
        val eqRows = p.equipped.rows.mapIndexed { i, r ->
            val inst = h.equipped[i]
            when {
                inst != null -> inst.raw ?: F.equippedRow(r.cells[1], inst.cells)
                F.isEmpty(r.cells[2]) -> r.raw
                else -> F.equippedRow(r.cells[1], null)
            }
        }
        val bpRows = body(p.backpack, h.backpack, F::backpackRow)
        val used = h.used
        F.setCapacity(doc, p.capacityLine, used)
        // Снизу вверх, чтобы номера строк не сдвигались.
        val tables = listOf(Triple(p.equipped, eqRows, 5), Triple(p.backpack, bpRows, 5)).sortedByDescending { it.first.header }
        for ((t, rows, w) in tables) F.replaceBody(doc, t, rows, w)
        val after = doc.text()
        val check = F.character(F.Doc(after))
        if (check.capacityUsed != used || check.counted != used) refuse("Не удалось пересчитать вместимость ${h.name}.")
        for (s in F.STATS) {
            val c = check.stats.getValue(s)
            if (c.value != p.stats.getValue(s).value || c.bonus != h.bonus.getValue(s)) {
                refuse("Не удалось пересчитать бонус от снаряжения ${h.name}.")
            }
        }
        val before = h.content
        val prevUsed = F.character(F.Doc(before)).capacityUsed
        if (prevUsed != used) notes.add(0, "вместимость $prevUsed → $used/${F.CAPACITY}")
        if (before == h.original && p.capacityUsed != p.counted) {
            warnings += "У ${h.name} в комментарии вместимости ${p.capacityUsed}, а вещей ${p.counted}. Число будет исправлено."
        }
        h.content = after
        val e = F.edit(before, after)
        val tail = if (notes.isEmpty()) "" else ": " + notes.joinToString(", ")
        return NoteWrite(h.path, before, after, e.find, e.replacement, "Карточка ${h.name}$tail")
    }

    private fun stashWrite(s: StashState): NoteWrite {
        val doc = F.Doc(s.original)
        F.replaceBody(doc, s.parsed, body(s.parsed, s.items, F::stashRow), 6)
        val after = doc.text()
        val check = F.stash(F.Doc(after))
        if (check.rows.count { F.stashItem(it) != null } != s.items.size) refuse("Не удалось обновить таблицу тайника.")
        val before = s.content
        s.content = after
        val e = F.edit(before, after)
        return NoteWrite(s.path, before, after, e.find, e.replacement, "Тайник")
    }

    /** Тело таблицы: экземпляры по порядку, прочие служебные строки сохраняются. */
    private fun body(t: F.Table, items: List<Instance>, render: (ItemCells) -> String): List<String> {
        val rows = items.map { it.raw ?: render(it.cells) }.toMutableList()
        val others = t.rows.filter { F.isEmpty(it.cells[1]) && !F.isPlaceholder(it) }
        if (others.isNotEmpty()) refuse("В таблице есть строка без названия предмета: ${others.first().raw}")
        return rows
    }

    fun scope(): ReviewScope = ReviewScope(
        slots.toSet(),
        heroes.values.filter { it.bonus != it.initialBonus }.associate { it.path to it.initialBonus },
    )

    private inner class Checkpoint {
        private val stepCount = steps.size
        private val warnCount = warnings.size
        private val savedSlots = slots.toSet()
        private val insts = all.values.map { i -> listOf<Any?>(i, i.cells, i.place, i.owner, i.requirementsKnown, i.raw, i.moved, i.gone) }
        private val hs = heroes.values.map { h -> listOf<Any>(h, h.equipped.toList(), h.backpack.toList(), h.bonus, h.content) }
        private val st = stash?.let { it.items.toList() to it.content }

        @Suppress("UNCHECKED_CAST")
        fun restore() {
            while (steps.size > stepCount) steps.removeAt(steps.lastIndex)
            while (warnings.size > warnCount) warnings.removeAt(warnings.lastIndex)
            slots.clear(); slots += savedSlots
            for (v in insts) {
                val i = v[0] as Instance
                i.cells = v[1] as ItemCells; i.place = v[2] as Place; i.owner = v[3] as String
                i.requirementsKnown = v[4] as Boolean; i.raw = v[5] as String?
                i.moved = v[6] as Boolean; i.gone = v[7] as Boolean
            }
            for (v in hs) {
                val h = v[0] as HeroState
                (v[1] as List<Instance?>).forEachIndexed { k, x -> h.equipped[k] = x }
                h.backpack.clear(); h.backpack += v[2] as List<Instance>
                h.bonus = v[3] as Map<String, Int>
                h.content = v[4] as String
            }
            st?.let { (items, c) -> stash!!.items.clear(); stash.items += items; stash.content = c }
        }
    }

    private fun checkpoint() = Checkpoint()

    companion object {
        fun baseName(path: String): String = path.substringAfterLast('/').removeSuffix(".md")

        /** Слот по папке каталога; заметки в корне `Предметы/` слота не задают. */
        fun catalogSlot(path: String): Slot? {
            val rest = path.substringAfter("/Предметы/", "")
            if (!rest.contains('/')) return null
            return ItemNoteParser.slotFromPath(path)?.let { if (it == Slot.RING_2) Slot.RING else it }
        }
    }
}
