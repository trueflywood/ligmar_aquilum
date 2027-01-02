package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.vision.ItemCardTextParser
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemNoteWriterTest {
    private val beltPath = "Ligmar Online/Предметы/Пояс/Легкий пояс.md"
    private val example = File("../docs/item-notes/legkiy-poyas-example.md").readText()

    private fun belt(
        quality: ItemQuality = ItemQuality.RARE,
        tier: ItemRank = ItemRank.I,
        power: Int = 2,
        agility: Double? = 1.0,
    ) = ParsedItem(
        name = "Легкий пояс",
        power = power,
        slotLabel = "Пояс",
        slot = Slot.BELT,
        tier = tier,
        quality = quality,
        stats = listOfNotNull(
            ParsedStat("evasion", "Уклонение", value = 4.0),
            agility?.let {
                ParsedStat("agility", "Ловкость", value = it, rangeMin = 1.0, rangeMax = 1.0, kind = StatKind.AFFIX)
            },
        ),
        requirements = ParsedRequirements(world = ItemRank.I, level = 4),
    )

    private class FakeAquilum : ItemNoteWriter.Transport {
        val notes = linkedMapOf<String, String>()
        val folders = mutableListOf("Ligmar Online", "Ligmar Online/Предметы", "Ligmar Online/Предметы/Пояс")
        val calls = mutableListOf<Pair<String, JSONObject>>()
        var allowWrite = true
        var tools = listOf("list_folders", "list_notes", "read_note", "create_note", "update_note", "sync_now")
        var syncOk = true

        fun writes() = calls.filter { it.first == "create_note" || it.first == "update_note" }

        override fun call(method: String, arguments: JSONObject): AquilumApi.Response {
            calls += method to JSONObject(arguments.toString())
            return when (method) {
                "list_tools" -> ok(
                    JSONObject().put(
                        "tools",
                        JSONArray(
                            tools.map { name ->
                                JSONObject().put("name", name).put(
                                    "inputSchema",
                                    JSONObject().put(
                                        "properties",
                                        JSONObject().put(
                                            "mode",
                                            JSONObject().put("enum", JSONArray(listOf("append", "findReplace"))),
                                        ),
                                    ),
                                )
                            },
                        ),
                    ),
                )
                "list_folders" -> ok(JSONObject().put("root", "/vault").put("folders", JSONArray(folders)))
                "list_notes" -> {
                    val folder = arguments.getString("folder")
                    val all = notes.keys.filter { it.startsWith("$folder/") }
                    val offset = arguments.getInt("offset")
                    // По одной заметке на страницу, чтобы проверить постраничное чтение.
                    val page = all.drop(offset).take(1)
                    val next = offset + page.size
                    ok(
                        JSONObject().put("notes", JSONArray(page))
                            .put("nextOffset", if (next < all.size) next else JSONObject.NULL),
                    )
                }
                "read_note" -> {
                    val path = arguments.getString("note")
                    val text = notes[path] ?: return fail("Заметка не найдена: $path")
                    val offset = arguments.getInt("offset")
                    val end = minOf(text.length, offset + 300)
                    val more = end < text.length
                    ok(
                        JSONObject().put("path", path).put("content", text.substring(offset, end))
                            .put("truncated", more)
                            .put("nextOffset", if (more) end else JSONObject.NULL),
                    )
                }
                "create_note" -> {
                    if (!allowWrite) return fail("Изменение заметок запрещено в настройках Aquilum")
                    val path = arguments.getString("path")
                    if (path in notes) return fail("уже есть")
                    notes[path] = arguments.getString("content")
                    ok(JSONObject().put("path", path).put("created", true))
                }
                "update_note" -> {
                    if (!allowWrite) return fail("Изменение заметок запрещено в настройках Aquilum")
                    val path = arguments.getString("note")
                    val text = notes.getValue(path)
                    val find = arguments.getString("find")
                    if (text.split(find).size != 2) return fail("find не однозначен")
                    notes[path] = text.replace(find, arguments.getString("content"))
                    ok(JSONObject().put("path", path).put("changed", true))
                }
                "sync_now" -> if (syncOk) ok(JSONObject().put("finished", true)) else fail("нет сети")
                else -> fail("Неизвестный инструмент: $method")
            }
        }

        private fun ok(result: JSONObject) = AquilumApi.Response(ok = true, json = "", result = result)
        private fun fail(error: String) = AquilumApi.Response(ok = false, json = "", error = error)
    }

    private fun plan(writer: ItemNoteWriter, item: ParsedItem): ItemNoteWriter.Plan =
        (writer.prepare(item) as ItemNoteWriter.Preparation.Ready).plan

    @Test
    fun prepare_does_not_write_and_create_follows_template() {
        val api = FakeAquilum()
        val writer = ItemNoteWriter(api)
        val plan = plan(writer, belt())
        assertTrue(api.writes().isEmpty())
        assertEquals(beltPath, plan.path)
        assertTrue(ItemSaveText.message(plan).contains("Такого предмета в базе нет"))

        val outcome = writer.commit(plan) as ItemNoteWriter.Outcome.Saved
        assertTrue(outcome.created)
        assertEquals(ItemNoteWriter.Sync.Done, outcome.sync)
        assertEquals("sync_now", api.calls.last().first)
        assertFalse(api.writes().single().second.getBoolean("open"))

        val template = File("../docs/item-notes/item-template.md").readText()
        val expected = template
            .replace("<!--Название предмета-->", "Легкий пояс")
            .replace(Regex("""<!--слот предмета:[^>]*-->"""), "пояс")
            .replace("<!--файл изображения-->", "легкий-пояс-редкий-i.png")
            .replace("<!--Ссылка на заметку слота-->", "Пояс")
            .replace("<!--Качество-->", "Редкий I")
            .replace("<!--Параметры-->", "Мощь: 2, Уклонение: 4, +1 Ловкость [1-1]")
            .replace("<!--Требования-->", "Мир: I, Уровень: 4")
        assertEquals(expected.trimEnd(), api.notes.getValue(beltPath).trimEnd())
    }

    @Test
    fun same_quality_and_parameters_are_already_saved() {
        val api = FakeAquilum().apply { notes[beltPath] = example }
        val result = ItemNoteWriter(api).prepare(belt())
        assertEquals(ItemNoteWriter.Preparation.AlreadySaved(beltPath), result)
        assertTrue(api.writes().isEmpty())
        assertTrue(ItemSaveText.alreadySaved(beltPath).startsWith("Предмет уже записан"))
    }

    @Test
    fun other_parameters_add_one_row_before_empty_row_with_same_icon() {
        val custom = example.replace("легкий-пояс-редкий-i.png", "моя-иконка.png")
        val api = FakeAquilum().apply {
            notes["Ligmar Online/Предметы/Пояс/Другой пояс.md"] = "# Другой пояс"
            notes[beltPath] = custom
        }
        val writer = ItemNoteWriter(api)
        val plan = plan(writer, belt(power = 3))
        assertTrue(api.writes().isEmpty())
        val message = ItemSaveText.message(plan)
        assertTrue(message.contains("Такой предмет уже есть в базе"))
        assertTrue(message.contains("уже записано с другими параметрами"))
        assertTrue(message.contains("Мощь: 2, Уклонение: 4, +1 Ловкость [1-1]"))

        writer.commit(plan)
        val args = api.writes().single().second
        assertEquals("findReplace", args.getString("mode"))
        val row = "| ![[моя-иконка.png]] | Редкий I | Мощь: 3, Уклонение: 4, +1 Ловкость [1-1] | Мир: I, Уровень: 4 |"
        assertEquals(custom.replace("| <!--q-empty--> | <!--q-empty--> | <!--q-empty--> | <!--q-empty--> |", "$row\n| <!--q-empty--> | <!--q-empty--> | <!--q-empty--> | <!--q-empty--> |"), api.notes[beltPath])
    }

    @Test
    fun new_quality_gets_its_own_icon() {
        val api = FakeAquilum().apply { notes[beltPath] = example }
        val plan = plan(ItemNoteWriter(api), belt(quality = ItemQuality.COMMON, tier = ItemRank.I))
        assertEquals("![[легкий-пояс-обычный-i.png]]", plan.icon)
        assertTrue(ItemSaveText.message(plan).contains("в заметке пока нет"))
    }

    @Test
    fun formatting_differences_are_still_duplicates() {
        val note = """
            ## Варианты

            | Изображение | Качество | Параметры | Требования |
            | --- | --- | --- | --- |
            | ![[a.png]] | Редкий I — ловкость | 4 уклонение, Мощь: 2, Ловкость: +1 [1 - 1] | |
        """.trimIndent()
        assertEquals(
            ItemNoteFormat.Insertion.Duplicate,
            ItemNoteFormat.insertVariant(note, "Легкий пояс", ItemNoteFormat.variantOf(belt())),
        )
        val insertion = ItemNoteFormat.insertVariant(note, "Легкий пояс", ItemNoteFormat.variantOf(belt(power = 5)))
            as ItemNoteFormat.Insertion.Row
        val updated = note.replace(insertion.find, insertion.replacement)
        assertEquals(2, ItemNoteParser.parse(updated, beltPath).variants.size)
    }

    @Test
    fun existing_alias_folder_and_spelling_are_reused() {
        val api = FakeAquilum().apply {
            folders.remove("Ligmar Online/Предметы/Пояс")
            folders += "Ligmar Online/Предметы/Шлем"
            notes["Ligmar Online/Предметы/Шлем/Тяжёлый шлем.md"] = example
        }
        val item = belt(power = 9).copy(name = "Тяжелый шлем", slotLabel = "Голова", slot = Slot.HELMET)
        assertEquals("Ligmar Online/Предметы/Шлем/Тяжёлый шлем.md", plan(ItemNoteWriter(api), item).path)
    }

    private fun flask(
        name: String = "Флакон здоровья",
        power: Int = 192,
    ) = ParsedItem(
        name = name,
        power = power,
        slotLabel = "Зелье",
        slot = Slot.POTION,
        tier = ItemRank.IV,
        quality = ItemQuality.EPIC,
        kind = "potion",
        requirements = ParsedRequirements(
            world = ItemRank.I,
            level = 20,
            healthPowder = if (name.contains("маны")) null else 12,
            manaPowder = if (name.contains("маны")) 12 else null,
        ),
    )

    private fun flaskNote(name: String, power: Int) = """
        ---
        name: $name
        category: зелье
        ---

        # $name

        ![[${name.lowercase().replace(' ', '-')}-эпический-iv.png]]

        ## Слот
        [[Зелье]]

        ## Варианты
        | Изображение | Качество | Параметры | Требования |
        | --- | --- | --- | --- |
        | ![[icon.png]] | Эпический IV | Мощь: $power | Мир: I, Уровень: 20${if (name.contains("маны")) ", Порошок маны: 12" else ", Порошок здоровья: 12"} |
        | <!--q-empty--> | <!--q-empty--> | <!--q-empty--> | <!--q-empty--> |
        <!--q-table:{"merges":[],"rows":[40,40],"cols":[131,99,210,130]}-->
    """.trimIndent()

    @Test
    fun flask_root_note_is_used_without_zelye_folder() {
        val path = "Ligmar Online/Предметы/Флакон здоровья.md"
        val api = FakeAquilum().apply { notes[path] = flaskNote("Флакон здоровья", 192) }
        assertFalse(api.folders.any { it.endsWith("/Зелье") })
        val result = ItemNoteWriter(api).prepare(flask())
        assertEquals(ItemNoteWriter.Preparation.AlreadySaved(path), result)
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun flask_other_parameters_add_row_to_root_note() {
        val path = "Ligmar Online/Предметы/Флакон здоровья.md"
        val api = FakeAquilum().apply {
            folders += "Ligmar Online/Предметы/Зелье"
            notes[path] = flaskNote("Флакон здоровья", 100)
        }
        val plan = plan(ItemNoteWriter(api), flask())
        assertEquals(path, plan.path)
        assertTrue(plan.change is ItemNoteWriter.Change.AddRow)
    }

    @Test
    fun mana_flask_new_note_is_created_in_items_root() {
        val api = FakeAquilum()
        val writer = ItemNoteWriter(api)
        val plan = plan(writer, flask(name = "Флакон маны"))
        assertEquals("Ligmar Online/Предметы/Флакон маны.md", plan.path)
        assertTrue(plan.change is ItemNoteWriter.Change.Create)
        val created = (plan.change as ItemNoteWriter.Change.Create).content
        assertTrue(created.contains("category: зелье"))
        assertTrue(created.contains("[[Зелье]]"))

        val saved = writer.commit(plan) as ItemNoteWriter.Outcome.Saved
        assertTrue(saved.created)
        assertTrue(api.notes.containsKey(plan.path))
        assertTrue(api.notes.keys.none { it.contains("/Зелье/") })
    }

    @Test
    fun flask_note_only_in_zelye_folder_is_refused() {
        val nested = "Ligmar Online/Предметы/Зелье/Флакон здоровья.md"
        val api = FakeAquilum().apply {
            folders += "Ligmar Online/Предметы/Зелье"
            notes[nested] = flaskNote("Флакон здоровья", 192)
        }
        val result = ItemNoteWriter(api).prepare(flask())
        assertTrue(result is ItemNoteWriter.Preparation.Refused)
        assertTrue((result as ItemNoteWriter.Preparation.Refused).message.contains(nested))
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun missing_folder_table_or_method_refuses() {
        val api = FakeAquilum()
        val writer = ItemNoteWriter(api)
        val ring = belt().copy(slotLabel = "Палец", slot = Slot.RING)
        assertTrue(writer.prepare(ring) is ItemNoteWriter.Preparation.Refused)

        api.notes[beltPath] = "# Легкий пояс\n"
        assertTrue(writer.prepare(belt()) is ItemNoteWriter.Preparation.Refused)

        api.tools = api.tools - "update_note"
        assertTrue(writer.prepare(belt()) is ItemNoteWriter.Preparation.Refused)
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun write_ban_and_concurrent_change_stop_saving() {
        val api = FakeAquilum().apply { notes[beltPath] = example }
        val writer = ItemNoteWriter(api)
        val plan = plan(writer, belt(power = 7))

        api.allowWrite = false
        val banned = writer.commit(plan) as ItemNoteWriter.Outcome.Failed
        assertTrue(banned.message.contains("Разрешить изменение заметок"))
        assertEquals(1, api.writes().size)
        assertTrue(api.calls.none { it.first == "sync_now" })

        api.allowWrite = true
        api.calls.clear()
        api.notes[beltPath] = example.replace("Мощь: 27", "Мощь: 28")
        assertTrue(writer.commit(plan) is ItemNoteWriter.Outcome.Failed)
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun sync_failure_or_absence_keeps_saved_result() {
        val api = FakeAquilum().apply { syncOk = false }
        val writer = ItemNoteWriter(api)
        val saved = writer.commit(plan(writer, belt())) as ItemNoteWriter.Outcome.Saved
        assertTrue(saved.sync is ItemNoteWriter.Sync.Failed)

        api.tools = api.tools - "sync_now"
        api.calls.clear()
        val again = writer.commit(plan(writer, belt(power = 8))) as ItemNoteWriter.Outcome.Saved
        assertEquals(ItemNoteWriter.Sync.Unsupported, again.sync)
        assertTrue(api.calls.none { it.first == "sync_now" })
    }

    @Test
    fun writable_item_keeps_only_recognized_fields() {
        val recognized = belt(agility = null).copy(power = null)
        val enriched = belt().copy(aquilumNotePath = beltPath)
        val writable = ItemNoteWriter.writableItem(recognized, enriched)
        assertEquals(null, writable.power)
        assertEquals(1, writable.stats.size)
        assertEquals(beltPath, writable.aquilumNotePath)
    }

    @Test
    fun fixture_items_round_trip_as_duplicates() {
        val parser = ItemCardTextParser()
        var checked = 0
        File("src/test/resources/screenshots/items").walk().filter { it.name == "ocr.txt" }.forEach { file ->
            val item = parser.parse(file.readText())
            val name = ItemNoteWriter.fileName(item.name) ?: return@forEach
            if (item.quality == ItemQuality.UNKNOWN || item.tier == ItemRank.UNKNOWN) return@forEach
            val variant = ItemNoteFormat.variantOf(item)
            if (variant.parameters.isBlank()) return@forEach
            val note = ItemNoteFormat.newNote(name, "Пояс", variant)
            assertEquals(file.path, ItemNoteFormat.Insertion.Duplicate, ItemNoteFormat.insertVariant(note, name, variant))
            checked++
        }
        assertTrue(checked > 20)
    }

    @Test
    fun parameters_cover_weapon_enchant_and_sockets() {
        val item = belt().copy(
            enchant = 2,
            gemSockets = GemSockets.of(2, 2),
            stats = listOf(
                ParsedStat("physicalAttack", "Физ. атака", min = 148.0, max = 349.0),
                ParsedStat("attackSpeed", "Скорость атаки", value = 0.83, unit = " удар/с"),
                ParsedStat("dmg", "Получаемый физ. урон", value = -1.0, unit = "%", rangeMin = 1.0, rangeMax = 1.0, kind = StatKind.AFFIX),
            ),
        )
        assertEquals(
            "Заточка: +2, Мощь: 2, Физ. атака: 148-349, Скорость атаки: 0.83 удар/с, " +
                "-1% Получаемый физ. урон [1-1], ◆ ◆ Пустые ячейки",
            ItemNoteFormat.parameters(item),
        )
    }
}
