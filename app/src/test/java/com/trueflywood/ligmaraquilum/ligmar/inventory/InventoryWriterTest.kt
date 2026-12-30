package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.PeerNoteTrace
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewFollowUp
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsBefore
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsChangeAdvisor
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryWriterTest {
    private val warrior = "Ligmar Online/Персонажи/Воин.md"
    private val guard = "Ligmar Online/Персонажи/Страж.md"
    private val stash = "Ligmar Online/Тайник.md"
    private val items = "Ligmar Online/Предметы"

    private fun fixture(name: String) =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/ligmar/$name")).bufferedReader().use { it.readText() }

    private class Fake : InventoryWriter.Transport {
        val notes = linkedMapOf<String, String>()
        val folders = mutableListOf("Ligmar Online", "Ligmar Online/Предметы")
        val calls = mutableListOf<Pair<String, JSONObject>>()
        var failWriteAt = -1
        var corrupt = false

        fun writes() = calls.filter { it.first == "create_note" || it.first == "update_note" }

        override fun call(method: String, arguments: JSONObject): AquilumApi.Response {
            calls += method to JSONObject(arguments.toString())
            return when (method) {
                "list_tools" -> ok(JSONObject().put("tools", JSONArray(
                    listOf("list_folders", "list_notes", "read_note", "create_note", "update_note", "sync_now").map {
                        JSONObject().put("name", it).put("inputSchema", JSONObject().put("properties",
                            JSONObject().put("mode", JSONObject().put("enum", JSONArray(listOf("replace", "findReplace"))))))
                    },
                )))
                "list_folders" -> ok(JSONObject().put("root", "/vault").put("folders", JSONArray(folders)))
                "list_notes" -> {
                    val folder = arguments.getString("folder")
                    ok(JSONObject().put("notes", JSONArray(notes.keys.filter { it.startsWith("$folder/") }))
                        .put("nextOffset", JSONObject.NULL))
                }
                "read_note" -> {
                    val path = arguments.getString("note")
                    val text = notes[path] ?: return fail("Заметка не найдена: $path")
                    ok(JSONObject().put("path", path).put("content", text).put("truncated", false))
                }
                "create_note" -> {
                    if (writes().size == failWriteAt) return fail("сбой")
                    val path = arguments.getString("path")
                    notes[path] = arguments.getString("content")
                    ok(JSONObject().put("path", path).put("created", true))
                }
                "update_note" -> {
                    if (writes().size == failWriteAt) return fail("сбой")
                    assertEquals("findReplace", arguments.getString("mode"))
                    val path = arguments.getString("note")
                    val text = notes.getValue(path)
                    val find = arguments.getString("find")
                    if (text.split(find).size != 2) return fail("find не однозначен")
                    notes[path] = text.replace(find, arguments.getString("content")) + if (corrupt) "x" else ""
                    ok(JSONObject().put("path", path).put("changed", true))
                }
                "sync_now" -> ok(JSONObject())
                else -> fail("Неизвестный инструмент: $method")
            }
        }

        private fun ok(r: JSONObject) = AquilumApi.Response(ok = true, json = "", result = r)
        private fun fail(e: String) = AquilumApi.Response(ok = false, json = "", error = e)
    }

    private fun api(): Fake = Fake().apply {
        notes[warrior] = fixture("warrior-fists.md")
        notes[guard] = fixture("guardian.md")
        notes[stash] = fixture("stash-live.md")
        for ((_, label) in InventoryWriter.gearSlots) folders += "$items/${if (label == "Плечи") "плечи" else label}"
        notes["$items/Пояс/Легкий пояс.md"] = java.io.File("../docs/item-notes/legkiy-poyas-example.md").readText()
    }

    private fun writer(api: Fake) = InventoryWriter(api, emptyList())

    private fun entry(w: InventoryWriter, owner: String, place: Place, name: String, quality: String? = null): InventoryEntry =
        w.load().owners.first { it.path == owner }.entries.first {
            it.ref.place == place && it.ref.name == name && (quality == null || it.ref.quality == quality)
        }

    private fun plan(p: InventoryWriter.Preparation): InventoryWriter.Plan {
        assertTrue(p.toString(), p is InventoryWriter.Preparation.Ready)
        return (p as InventoryWriter.Preparation.Ready).plan
    }

    private fun refused(p: InventoryWriter.Preparation): String {
        assertTrue(p.toString(), p is InventoryWriter.Preparation.Refused)
        return (p as InventoryWriter.Preparation.Refused).message
    }

    private fun run(w: InventoryWriter, vararg moves: Move): InventoryWriter.Plan {
        val p = plan(w.prepareMoves(moves.toList()))
        val o = w.commit(p)
        assertTrue(o.toString(), o.ok)
        return p
    }

    private fun card(api: Fake, path: String) = InventoryFormat.character(InventoryFormat.Doc(api.notes.getValue(path)))
    private fun pack(api: Fake, path: String) = card(api, path).backpack.rows.mapNotNull(InventoryFormat::backpackItem)
    private fun worn(api: Fake, path: String, slot: Slot) = InventoryFormat.equippedItem(card(api, path).equipped.rows[InventoryFormat.slotIndex(slot)])
    private fun stored(api: Fake) = InventoryFormat.stash(InventoryFormat.Doc(api.notes.getValue(stash))).rows.mapNotNull(InventoryFormat::stashItem)

    private fun helmet(strength: Int = 10, power: Int = 50) = ParsedItem(
        name = "Тяжёлый шлем",
        power = power,
        slotLabel = "Голова",
        slot = Slot.HELMET,
        tier = ItemRank.III,
        quality = ItemQuality.RARE,
        stats = listOf(
            ParsedStat("health", "Здоровье", value = 30.0),
            ParsedStat("strength", "Сила", value = 2.0, rangeMin = 1.0, rangeMax = 3.0, kind = StatKind.AFFIX),
        ),
        requirements = ParsedRequirements(world = ItemRank.I, level = 10, strength = strength),
    )

    private fun emptySlot(api: Fake, path: String, slot: Slot) {
        val doc = InventoryFormat.Doc(api.notes.getValue(path))
        val c = InventoryFormat.character(doc)
        val r = c.equipped.rows[InventoryFormat.slotIndex(slot)]
        doc.lines[r.line] = InventoryFormat.equippedRow(r.cells[1], null)
        InventoryFormat.setCapacity(doc, c.capacityLine, c.counted - 1)
        api.notes[path] = doc.text()
    }

    private fun fill(api: Fake, path: String) {
        val doc = InventoryFormat.Doc(api.notes.getValue(path))
        val c = InventoryFormat.character(doc)
        val extra = (c.counted until 40).map { "| ![[x.png]] | [[Меч]] | Обычный I | Мощь: $it | Уровень: 1 |" }
        InventoryFormat.setCapacity(doc, c.capacityLine, 40)
        InventoryFormat.replaceBody(doc, c.backpack, c.backpack.rows.map { it.raw } + extra, 5)
        api.notes[path] = doc.text()
    }

    @Test
    fun live_notes_load_and_capacity_comes_from_comment() {
        val api = api()
        val snap = writer(api).load()
        assertTrue(snap.owners.all { it.problem == null })
        assertEquals(14, snap.owners.first { it.path == warrior }.used)
        assertEquals(21, snap.stash!!.entries.size)
        val flask = snap.owners.first { it.path == warrior }.entries.first { it.ref.name == "Флакон здоровья" }
        assertFalse(flask.movable)
        val parsed = CharacterCardParser.parse(api.notes.getValue(warrior), warrior)
        assertEquals(14, parsed.backpackUsed)
        assertEquals(40, parsed.backpackCapacity)
    }

    @Test
    fun old_formats_are_not_written() {
        val api = api()
        api.notes[stash] = fixture("stash.md")
        api.notes[guard] = fixture("warrior.md")
        val w = writer(api)
        val snap = w.load()
        assertNotNull(snap.stash!!.problem)
        assertNotNull(snap.owners.first { it.path == guard }.problem)
        val e = entry(w, warrior, Place.BACKPACK, "Тяжёлые рукавицы")
        assertTrue(refused(w.prepareMoves(listOf(Move(MoveKind.STASH, e.ref)))).contains("Тайник"))
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun add_to_empty_slot_writes_catalog_and_inventory_once() {
        val api = api()
        emptySlot(api, warrior, Slot.HELMET)
        val w = writer(api)
        val p = plan(w.prepareAdd(helmet(), warrior))
        assertTrue(api.writes().isEmpty())
        assertTrue(w.commit(p).ok)
        assertTrue(api.notes.containsKey("$items/Голова/Тяжёлый шлем.md"))
        assertEquals("Тяжёлый шлем", worn(api, warrior, Slot.HELMET)!!.name)
        val c = card(api, warrior)
        assertEquals(14, c.capacityUsed)
        assertEquals(2, c.stats.getValue("Сила").bonus)
        assertEquals(74, c.stats.getValue("Сила").value)
        assertEquals(3, c.stats.getValue("Живучесть").bonus)
        assertEquals(setOf(warrior), p.scope.bonusBefore.keys)
        assertEquals(setOf(Slot.HELMET), p.scope.slots)
    }

    @Test
    fun add_placement_rules() {
        val api = api()
        val w = writer(api)
        val before = worn(api, warrior, Slot.HELMET)!!
        assertTrue(w.commit(plan(w.prepareAdd(helmet(), warrior))).ok)
        assertEquals(before, worn(api, warrior, Slot.HELMET))
        assertEquals(3, pack(api, warrior).size)

        // Тот же вариант: каталог не дублируется, экземпляр отдельной строкой.
        val catalog = api.notes.getValue("$items/Голова/Тяжёлый шлем.md")
        val again = plan(w.prepareAdd(helmet(), warrior, Placement.EQUIP))
        assertEquals(1, again.steps.size)
        assertTrue(w.commit(again).ok)
        assertEquals(catalog, api.notes.getValue("$items/Голова/Тяжёлый шлем.md"))
        assertEquals("Редкий III", worn(api, warrior, Slot.HELMET)!!.quality)
        assertEquals(4, pack(api, warrior).size)
        assertTrue(pack(api, warrior).any { it.quality == before.quality && it.params == before.params })

        emptySlot(api, guard, Slot.HELMET)
        assertTrue(w.commit(plan(w.prepareAdd(helmet(power = 51), guard, Placement.BACKPACK))).ok)
        assertNull(worn(api, guard, Slot.HELMET))

        val red = plan(w.prepareAdd(helmet(strength = 500, power = 52), guard))
        assertTrue(red.warnings.single().contains("Сила"))
        assertTrue(w.commit(red).ok)
        assertNull(worn(api, guard, Slot.HELMET))

        assertTrue(w.commit(plan(w.prepareAdd(helmet(power = 53), null))).ok)
        val last = stored(api).last()
        assertEquals("Тяжёлый шлем", last.name)
        assertEquals(InventoryFormat.EMPTY, last.enchantOption)
    }

    @Test
    fun flasks_cannot_be_added_or_moved() {
        val api = api()
        val w = writer(api)
        refused(w.prepareAdd(ParsedItem(name = "Флакон здоровья", slot = Slot.POTION, quality = ItemQuality.COMMON, tier = ItemRank.I, power = 1), warrior))
        val flask = entry(w, warrior, Place.EQUIPPED, "Флакон здоровья")
        refused(w.prepareMoves(listOf(Move(MoveKind.UNEQUIP, flask.ref))))
    }

    @Test
    fun equip_from_stash_goes_through_backpack() {
        val api = api()
        val w = writer(api)
        val e = entry(w, stash, Place.STASH, "Меч")
        val p = plan(w.prepareMoves(listOf(Move(MoveKind.EQUIP, e.ref, warrior))))
        assertEquals(2, p.steps.size)
        assertEquals(listOf(warrior, stash), p.steps[0].writes.map { it.path })
        assertTrue(w.commit(p).ok)
        assertEquals("Меч", worn(api, warrior, Slot.WEAPON)!!.name)
        assertTrue(pack(api, warrior).any { it.name == "Кастеты" })
        assertFalse(stored(api).any { it.name == "Меч" })
        assertEquals(15, card(api, warrior).capacityUsed)
        assertEquals(1, card(api, warrior).stats.getValue("Сила").bonus)
    }

    @Test
    fun replace_keeps_old_in_backpack_and_recalculates_bonus() {
        val api = api()
        api.notes[warrior] = api.notes.getValue(warrior).replace("## Уровень: 24", "## Уровень: 30")
        val w = writer(api)
        val e = entry(w, warrior, Place.BACKPACK, "Тяжёлые сапоги")
        val old = worn(api, warrior, Slot.BOOTS)!!
        run(w, Move(MoveKind.EQUIP, e.ref))
        assertEquals(e.cells.params, worn(api, warrior, Slot.BOOTS)!!.params)
        assertTrue(pack(api, warrior).any { it.params == old.params })
        val c = card(api, warrior)
        assertEquals(14, c.capacityUsed)
        assertEquals(0, c.stats.getValue("Ловкость").bonus)
        assertEquals(5, c.stats.getValue("Живучесть").bonus)
        assertEquals(9, c.stats.getValue("Живучесть").value)
        assertEquals(21, stored(api).size)
    }

    @Test
    fun equip_refuses_unmet_requirements_and_foreign_backpack() {
        val api = api()
        val w = writer(api)
        val boots = entry(w, warrior, Place.BACKPACK, "Тяжёлые сапоги")
        assertTrue(refused(w.prepareMoves(listOf(Move(MoveKind.EQUIP, boots.ref)))).contains("уровня"))
        assertTrue(refused(w.prepareMoves(listOf(Move(MoveKind.EQUIP, boots.ref, guard)))).contains("передайте"))
    }

    @Test
    fun unequip_takes_requirements_from_catalog() {
        val api = api()
        val w = writer(api)
        val belt = entry(w, warrior, Place.EQUIPPED, "Легкий пояс")
        val p = run(w, Move(MoveKind.UNEQUIP, belt.ref))
        assertTrue(p.warnings.isEmpty())
        assertNull(worn(api, warrior, Slot.BELT))
        assertTrue(api.notes.getValue(warrior).contains("| <!--q-empty--> | [[Пояс]] | [[—]] | — | — |"))
        assertEquals("Мир: I, Уровень: 18", pack(api, warrior).last().requirements)
        assertEquals(14, card(api, warrior).capacityUsed)

        val cloak = entry(w, warrior, Place.EQUIPPED, "Плащ")
        val q = run(w, Move(MoveKind.UNEQUIP, cloak.ref))
        assertEquals(1, q.warnings.size)
        assertEquals(InventoryFormat.EMPTY, pack(api, warrior).last().requirements)
    }

    @Test
    fun stash_round_trip_preserves_fields() {
        val api = api()
        val w = writer(api)
        val e = entry(w, warrior, Place.BACKPACK, "Тяжёлые сапоги")
        val p = run(w, Move(MoveKind.STASH, e.ref))
        assertEquals(listOf(stash, warrior), p.steps.single().writes.map { it.path })
        assertEquals(e.cells, stored(api).last())
        assertEquals(13, card(api, warrior).capacityUsed)
        val s = entry(w, stash, Place.STASH, "Тяжёлые сапоги", "Эпический IV — защита")
        run(w, Move(MoveKind.TAKE, s.ref, warrior))
        assertEquals(e.cells, pack(api, warrior).last())
        assertEquals(fixture("stash-live.md"), api.notes.getValue(stash))
    }

    @Test
    fun known_enchant_option_is_kept() {
        val api = api()
        api.notes["$items/Пояс/Легкий пояс.md"] = """
            ## Варианты
            | Изображение | Качество | Параметры | Требования | Возможность заточки |
            | --- | --- | --- | --- | --- |
            | ![[b.png]] | Обычный III | Мощь: 27, Уклонение: 25 | Мир: I, Уровень: 18 | Да |
        """.trimIndent()
        val w = writer(api)
        run(w, Move(MoveKind.STASH, entry(w, warrior, Place.EQUIPPED, "Легкий пояс").ref))
        assertEquals("Да", stored(api).last().enchantOption)
    }

    @Test
    fun give_goes_through_stash() {
        val api = api()
        val w = writer(api)
        val e = entry(w, warrior, Place.EQUIPPED, "Легкий пояс")
        val p = run(w, Move(MoveKind.GIVE, e.ref, guard))
        assertEquals(3, p.steps.size)
        assertEquals(listOf(stash, warrior), p.steps[1].writes.map { it.path })
        assertEquals(listOf(guard, stash), p.steps[2].writes.map { it.path })
        assertEquals("Легкий пояс", pack(api, guard).last().name)
        assertEquals("Волшебная сумка", worn(api, guard, Slot.BELT)!!.name)
        assertEquals(13, card(api, warrior).capacityUsed)
        assertEquals(22, card(api, guard).capacityUsed)
        assertEquals(fixture("stash-live.md"), api.notes.getValue(stash))
    }

    @Test
    fun sell_only_from_backpack() {
        val api = api()
        val w = writer(api)
        val belt = entry(w, warrior, Place.EQUIPPED, "Легкий пояс")
        assertEquals(2, run(w, Move(MoveKind.SELL, belt.ref)).steps.size)
        assertTrue(api.notes.containsKey("$items/Пояс/Легкий пояс.md"))
        assertEquals(13, card(api, warrior).capacityUsed)
        val s = entry(w, stash, Place.STASH, "Молот")
        refused(w.prepareMoves(listOf(Move(MoveKind.SELL, s.ref))))
        assertEquals(2, run(w, Move(MoveKind.SELL, s.ref, guard)).steps.size)
        assertFalse(stored(api).any { it.name == "Молот" })
        assertEquals(21, card(api, guard).capacityUsed)
    }

    @Test
    fun capacity_limit() {
        val api = api()
        fill(api, warrior)
        val w = writer(api)
        val cloak = entry(w, warrior, Place.EQUIPPED, "Плащ")
        val s = entry(w, stash, Place.STASH, "Меч")
        refused(w.prepareMoves(listOf(Move(MoveKind.UNEQUIP, cloak.ref))))
        refused(w.prepareMoves(listOf(Move(MoveKind.TAKE, s.ref, warrior))))
        refused(w.prepareMoves(listOf(Move(MoveKind.EQUIP, s.ref, warrior))))
        refused(w.prepareAdd(helmet(), warrior))
        run(w, Move(MoveKind.STASH, cloak.ref))
        assertEquals(39, card(api, warrior).capacityUsed)
        assertNull(worn(api, warrior, Slot.CLOAK))
    }

    @Test
    fun identical_rows_are_moved_one_at_a_time() {
        val api = api()
        val text = api.notes.getValue(warrior)
        val line = text.lines().first { it.contains("[[Тяжёлые рукавицы]] | Редкий III") }
        api.notes[warrior] = text.replace(line, "$line\n$line").replace("14/40", "15/40")
        val w = writer(api)
        val rows = w.load().owners.first { it.path == warrior }.entries.filter { it.ref.place == Place.BACKPACK }
        run(w, Move(MoveKind.SELL, rows[1].ref))
        assertEquals(2, pack(api, warrior).size)
        run(w, Move(MoveKind.SELL, entry(w, warrior, Place.BACKPACK, "Тяжёлые рукавицы").ref))
        run(w, Move(MoveKind.SELL, entry(w, warrior, Place.BACKPACK, "Тяжёлые сапоги").ref))
        assertTrue(pack(api, warrior).isEmpty())
        assertTrue(api.notes.getValue(warrior).contains(InventoryFormat.emptyRow(5)))
        assertTrue(api.notes.getValue(warrior).contains("<!--q-table:{\"merges\":[],\"rows\":[40,40],\"cols\":[131,95,99,210,130]}-->"))
        run(w, Move(MoveKind.TAKE, entry(w, stash, Place.STASH, "Меч").ref, warrior))
        assertEquals(1, card(api, warrior).backpack.rows.size)
    }

    @Test
    fun description_and_other_stash_table_untouched() {
        val api = api()
        val w = writer(api)
        run(w, Move(MoveKind.GIVE, entry(w, warrior, Place.EQUIPPED, "Металлическое кольцо").ref, guard))
        val head = fixture("warrior-fists.md").substringBefore("## Характеристики")
        assertTrue(api.notes.getValue(warrior).startsWith(head))
        assertTrue(api.notes.getValue(stash).endsWith(fixture("stash-live.md").substringAfter("## Другое")))
    }

    @Test
    fun failure_stops_and_reports_done_steps() {
        val api = api()
        val w = writer(api)
        val p = plan(w.prepareMoves(listOf(Move(MoveKind.GIVE, entry(w, warrior, Place.BACKPACK, "Тяжёлые рукавицы").ref, guard))))
        api.failWriteAt = 4
        val o = w.commit(p)
        assertFalse(o.ok)
        assertEquals(1, o.done.size)
        assertTrue(o.error!!.contains("двух местах"))
        assertTrue(InventoryText.outcome(o).contains("Уже сделано"))
        assertEquals(4, api.writes().size)
    }

    @Test
    fun stale_plan_and_bad_readback_are_rejected() {
        val api = api()
        val w = writer(api)
        val ref = entry(w, warrior, Place.BACKPACK, "Тяжёлые рукавицы").ref
        val p = plan(w.prepareMoves(listOf(Move(MoveKind.SELL, ref))))
        api.notes[warrior] = api.notes.getValue(warrior).replace("## Уровень: 24", "## Уровень: 25")
        assertFalse(w.commit(p).ok)
        assertTrue(api.writes().isEmpty())
        val q = plan(w.prepareMoves(listOf(Move(MoveKind.SELL, ref))))
        api.corrupt = true
        assertFalse(w.commit(q).ok)
    }

    @Test
    fun several_moves_run_in_order_and_stop_on_impossible() {
        val api = api()
        val w = writer(api)
        val a = entry(w, warrior, Place.BACKPACK, "Тяжёлые рукавицы").ref
        val b = entry(w, warrior, Place.BACKPACK, "Тяжёлые сапоги").ref
        val c = entry(w, warrior, Place.EQUIPPED, "Легкий пояс").ref
        val p = plan(w.prepareMoves(listOf(
            Move(MoveKind.SELL, c, number = 4),
            Move(MoveKind.EQUIP, b, number = 3),
            Move(MoveKind.STASH, a, number = 1),
        )))
        assertEquals(1, p.steps.size)
        assertTrue(p.stopped!!.contains("Пункт 3"))
        assertTrue(w.commit(p).ok)
        assertNotNull(worn(api, warrior, Slot.BELT))
    }

    @Test
    fun displaced_item_needs_replacement_first() {
        val api = api()
        api.notes[warrior] = api.notes.getValue(warrior).replace("## Уровень: 24", "## Уровень: 30")
        val w = writer(api)
        val old = entry(w, warrior, Place.EQUIPPED, "Тяжёлые сапоги").ref.copy(row = null)
        val new = entry(w, warrior, Place.BACKPACK, "Тяжёлые сапоги").ref.copy(row = null)
        val sell = Move(MoveKind.SELL, old, warrior, afterReplacement = true, number = 2)
        refused(w.prepareMoves(listOf(sell)))
        val p = run(w, Move(MoveKind.EQUIP, new, warrior, number = 1), sell)
        assertNull(p.stopped)
        assertEquals(13, card(api, warrior).capacityUsed)
    }

    @Test
    fun chain_runs_one_step_at_a_time() {
        val api = api()
        val w = writer(api)
        val catalog = "# Кастеты\n\n## Варианты\n| Качество | Параметры | Требования |\n| --- | --- | --- |\n" +
            "| Обычный II | Мощь: 8, Физ. атака: 24-28, 1.43 удар/с | Мир: I, Класс: Воин, Уровень: 1 |"
        api.notes["$items/Оружие/Кастеты.md"] = catalog
        val fists = PeerNoteTrace(
            place = "equipped",
            itemName = "Кастеты",
            noteFound = true,
            notePath = "$items/Оружие/Кастеты.md",
            noteMarkdown = catalog,
        )
        val advisor = StatsChangeAdvisor()
        fun ctx() = context(api).let { it.copy(characters = it.characters.take(1), peerNoteTraces = listOf(fists)) }
        fun next(scope: ReviewScope, previous: ReviewFollowUp) =
            advisor.nextStepAfterMove(scope, ctx(), previous, w::firstPossible)

        val first = next(ReviewScope(setOf(Slot.WEAPON, Slot.GLOVES), emptyMap()), ReviewFollowUp())
        val take = first.advice.single()
        assertEquals("Достать из тайника в рюкзак Воин", take.action)
        assertEquals("Меч (Редкий II)", take.item)
        assertTrue(api.writes().isEmpty())
        val p1 = run(w, take.move!!)
        assertEquals(1, p1.steps.size)
        assertEquals("Кастеты", worn(api, warrior, Slot.WEAPON)?.name)

        var review = next(p1.scope, first.followUp)
        val equip = review.advice.single()
        assertEquals("Надеть", equip.action)
        assertEquals("Меч (Редкий II)", equip.item)
        val p2 = run(w, equip.move!!)
        assertEquals(1, p2.steps.size)
        assertEquals("Меч", worn(api, warrior, Slot.WEAPON)?.name)

        // Дальше по одному совету, пока выполнимые не кончатся.
        review = next(p2.scope, review.followUp)
        val seen = ArrayList<String>()
        while (review.advice.singleOrNull()?.move != null) {
            assertEquals(1, review.advice.size)
            val step = review.advice.single()
            seen += "${step.action}: ${step.item}"
            assertTrue(seen.toString(), seen.size < 30)
            review = next(run(w, step.move!!).scope, review.followUp)
        }
        assertTrue(review.advice.size <= 1)
        assertTrue(seen.toString(), "Продать: Кастеты (Обычный II)" in seen)
        assertTrue(seen.toString(), "Продать: Тяжёлые рукавицы (Редкий III)" in seen)
        assertEquals(seen.size, seen.distinct().size)
        assertTrue(pack(api, warrior).none { it.name == "Кастеты" })
    }

    @Test
    fun full_inventory_skips_to_possible_step() {
        val api = api()
        fill(api, warrior)
        val w = writer(api)
        val ctx = context(api).let { it.copy(characters = it.characters.take(1)) }
        val scope = ReviewScope(setOf(Slot.WEAPON), emptyMap())
        val advisor = StatsChangeAdvisor()
        assertEquals(MoveKind.TAKE, advisor.reviewAfterMove(scope, ctx).advice.first().move!!.kind)
        val step = advisor.nextStepAfterMove(scope, ctx, possible = w::firstPossible).advice.single()
        assertEquals(MoveKind.SELL, step.move!!.kind)
        plan(w.prepareMoves(listOf(step.move!!)))
        assertTrue(api.writes().isEmpty())
    }

    private fun context(api: Fake) = AdviceContext(
        characters = listOf(warrior, guard).map { CharacterCardParser.parse(api.notes.getValue(it), it) },
        stash = StashParser.parse(api.notes.getValue(stash), stash),
    )

    @Test
    fun review_advice_carries_executable_moves() {
        val api = api()
        val w = writer(api)
        val review = StatsChangeAdvisor().review("Воин", StatsBefore(20, emptyMap()), context(api))!!
        val moves = review.advice.mapNotNull { it.move }
        assertTrue(moves.isNotEmpty())
        for (m in moves) {
            assertFalse("$m", m.afterReplacement || m.thenEquip)
            val r = w.prepareMoves(listOf(m))
            assertTrue("$m -> $r", r is InventoryWriter.Preparation.Ready)
            if (m.kind != MoveKind.GIVE) assertEquals("$m", 1, plan(r).steps.size)
        }
        assertTrue(review.advice.filter { it.verdict == Verdict.DISASSEMBLE }.all { it.move == null })
    }

    @Test
    fun review_after_move_covers_slot_and_bonus_changes() {
        val api = api()
        val ctx = context(api)
        val advisor = StatsChangeAdvisor()
        val one = advisor.reviewAfterMove(ReviewScope(setOf(Slot.BOOTS), emptyMap()), ctx)
        assertTrue(one.advice.isNotEmpty())
        assertTrue(one.advice.all { it.slot == "Ступни" })
        assertTrue(one.advice.none { it.verdict == Verdict.KEEP && !it.warning })
        val all = advisor.reviewAfterMove(
            ReviewScope(setOf(Slot.BOOTS), mapOf(warrior to mapOf("Сила" to 0, "Ловкость" to 0, "Живучесть" to 5, "Интеллект" to 0))),
            ctx,
        )
        assertTrue(all.advice.any { it.slot != "Ступни" })
        assertTrue(all.changes.single().contains("Ловкость 47 → 48"))
    }

    @Test
    fun bonus_parsing() {
        assertEquals(mapOf("Сила" to 2, "Ловкость" to 1), InventoryFormat.bonuses("Мощь: 5, +2 Сила [1-3], Ловкость: +1 [1-2], +5 Защита"))
        assertTrue(InventoryFormat.bonuses("+3 Сила удара, -10% Требования [10-20]").isEmpty())
    }

    @Test
    fun default_recipient_follows_advice() {
        val snap = writer(api()).load()
        assertEquals(guard, InventoryText.defaultRecipient(Advice(Verdict.GIVE, "", "", "Страж"), snap, "Воин"))
        assertNull(InventoryText.defaultRecipient(Advice(Verdict.STASH, "", "", "Тайник"), snap, "Воин"))
        assertEquals(warrior, InventoryText.defaultRecipient(Advice(Verdict.SELL, "", ""), snap, "Воин"))
    }
}
