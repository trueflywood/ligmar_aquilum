package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryText
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryWriter
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemImageImportTest {
    private val items = "Ligmar Online/Предметы"
    private val beltPath = "$items/Пояс/Легкий пояс.md"
    private val stash = "Ligmar Online/Тайник.md"
    private val icon = "легкий-пояс-редкий-i.png"
    private val stored = "Files/$icon"
    private val example = File("../docs/item-notes/legkiy-poyas-example.md").readText()

    private fun belt(power: Int = 2) = ParsedItem(
        name = "Легкий пояс",
        power = power,
        slotLabel = "Пояс",
        slot = Slot.BELT,
        tier = ItemRank.I,
        quality = ItemQuality.RARE,
        stats = listOf(ParsedStat("evasion", "Уклонение", value = 4.0)),
        requirements = ParsedRequirements(world = ItemRank.I, level = 4),
    )

    /** Повторяет поведение `import_image` из Aquilum. */
    private inner class FakeAquilum {
        val notes = linkedMapOf<String, String>()
        val files = linkedMapOf<String, String>()
        val shared = hashMapOf<String, String>()
        val calls = mutableListOf<Pair<String, JSONObject>>()
        var tools = listOf("list_folders", "list_notes", "read_note", "create_note", "update_note", "import_image", "sync_now")
        var allowWrite = true
        var imageError: String? = null
        var noteError: String? = null
        var rename: String? = null
        var created = 0

        fun writes() = calls.map { it.first }.filter { it in setOf("import_image", "create_note", "update_note") }

        fun image(bytes: String = "crop") = object : ItemImage {
            override fun <T> share(block: (source: String) -> T): T {
                val uri = "content://app.fileprovider/aquilum_images/icon.png"
                shared[uri] = bytes
                try {
                    return block(uri)
                } finally {
                    shared.remove(uri)
                }
            }
        }

        fun call(method: String, arguments: JSONObject): AquilumApi.Response {
            calls += method to JSONObject(arguments.toString())
            if (method !in tools && method != "list_tools") return fail("Неизвестный инструмент: $method")
            return when (method) {
                "list_tools" -> ok(
                    JSONObject().put(
                        "tools",
                        JSONArray(
                            tools.map {
                                val mode = JSONObject().put("enum", JSONArray(listOf("findReplace")))
                                JSONObject().put("name", it)
                                    .put("inputSchema", JSONObject().put("properties", JSONObject().put("mode", mode)))
                            },
                        ),
                    ),
                )
                "list_folders" -> ok(
                    JSONObject().put("root", "/vault")
                        .put("folders", JSONArray(listOf("Files", "Иконки", "Ligmar Online", items, "$items/Пояс"))),
                )
                "list_notes" -> {
                    val folder = arguments.getString("folder")
                    ok(
                        JSONObject().put("notes", JSONArray(notes.keys.filter { it.startsWith("$folder/") }))
                            .put("nextOffset", JSONObject.NULL),
                    )
                }
                "read_note" -> {
                    val path = arguments.getString("note")
                    val text = notes[path] ?: return fail("Заметка не найдена: $path")
                    ok(JSONObject().put("path", path).put("content", text).put("truncated", false))
                }
                "import_image" -> {
                    if (!allowWrite) return fail("Изменение заметок запрещено в настройках Aquilum")
                    imageError?.let { return fail(it) }
                    val source = arguments.getString("path")
                    val bytes = shared[source] ?: return fail("Не удалось прочитать $source: нет права чтения")
                    val path = arguments.optString("folder", "Files") + "/" + (rename ?: arguments.getString("name"))
                    val existing = files[path]
                    if (existing != null && existing != bytes) {
                        return fail("В базе уже есть другой файл с таким именем: $path")
                    }
                    if (existing == null) {
                        files[path] = bytes
                        created++
                    }
                    ok(JSONObject().put("path", path).put("workspace", "/vault").put("created", existing == null))
                }
                "create_note" -> {
                    if (!allowWrite) return fail("Изменение заметок запрещено в настройках Aquilum")
                    noteError?.let { return fail(it) }
                    val path = arguments.getString("path")
                    notes[path] = arguments.getString("content")
                    ok(JSONObject().put("path", path).put("created", true))
                }
                "update_note" -> {
                    if (!allowWrite) return fail("Изменение заметок запрещено в настройках Aquilum")
                    noteError?.let { return fail(it) }
                    val path = arguments.getString("note")
                    val text = notes.getValue(path)
                    val find = arguments.getString("find")
                    if (text.split(find).size != 2) return fail("find не однозначен")
                    notes[path] = text.replace(find, arguments.getString("content"))
                    ok(JSONObject().put("path", path).put("changed", true))
                }
                "sync_now" -> ok(JSONObject())
                else -> fail("Неизвестный инструмент: $method")
            }
        }

        private fun ok(result: JSONObject) = AquilumApi.Response(ok = true, json = "", result = result)
        private fun fail(error: String) = AquilumApi.Response(ok = false, json = "", error = error)
    }

    private fun writer(api: FakeAquilum, bytes: String? = "crop") =
        ItemNoteWriter({ m, a -> api.call(m, a) }, bytes?.let(api::image))

    private fun plan(writer: ItemNoteWriter, item: ParsedItem = belt()): ItemNoteWriter.Plan {
        val prep = writer.prepare(item)
        assertTrue(prep.toString(), prep is ItemNoteWriter.Preparation.Ready)
        return (prep as ItemNoteWriter.Preparation.Ready).plan
    }

    private fun save(writer: ItemNoteWriter, item: ParsedItem = belt()): ItemNoteWriter.Outcome.Saved {
        val outcome = writer.commit(plan(writer, item))
        assertTrue(outcome.toString(), outcome is ItemNoteWriter.Outcome.Saved)
        return outcome as ItemNoteWriter.Outcome.Saved
    }

    @Test
    fun image_is_stored_before_the_note_that_links_it() {
        val api = FakeAquilum()
        val writer = writer(api)
        val plan = plan(writer)
        assertTrue("до подтверждения ничего не пишется", api.writes().isEmpty())
        assertTrue(ItemSaveText.message(plan).contains("будет сохранена в базу"))

        val outcome = writer.commit(plan) as ItemNoteWriter.Outcome.Saved
        assertEquals(listOf("import_image", "create_note"), api.writes())
        val args = api.calls.first { it.first == "import_image" }.second
        assertEquals(icon, args.getString("name"))
        assertTrue(args.getString("path").startsWith("content://"))
        assertFalse(args.has("folder"))
        assertEquals(mapOf(stored to "crop"), api.files)
        assertTrue(api.shared.isEmpty())
        assertEquals(2, api.notes.getValue(beltPath).split("![[$icon]]").size - 1)
        assertEquals(ItemImageImport.Stored(stored, true, "![[$icon]]"), outcome.image)
        assertTrue(ItemSaveText.outcome(outcome).contains("Иконка сохранена: $stored"))
    }

    @Test
    fun new_quality_in_existing_note_gets_its_file() {
        val api = FakeAquilum().apply { notes[beltPath] = example }
        save(writer(api), belt().copy(quality = ItemQuality.EPIC))
        assertEquals(listOf("import_image", "update_note"), api.writes())
        assertTrue("Files/легкий-пояс-эпический-i.png" in api.files)
        assertTrue(api.notes.getValue(beltPath).contains("| ![[легкий-пояс-эпический-i.png]] | Эпический I |"))
    }

    @Test
    fun note_links_the_name_returned_by_aquilum() {
        val api = FakeAquilum().apply { rename = "другое.png" }
        save(writer(api))
        val note = api.notes.getValue(beltPath)
        assertTrue(note.contains("![[другое.png]]"))
        assertFalse(note.contains(icon))

        api.notes[beltPath] = example
        save(writer(api), belt().copy(quality = ItemQuality.EPIC))
        assertTrue(api.notes.getValue(beltPath).contains("| ![[другое.png]] | Эпический I |"))
    }

    @Test
    fun repeated_save_does_not_write_the_file_twice() {
        val api = FakeAquilum()
        save(writer(api))
        api.calls.clear()

        // Полностью такой же предмет не записывается вовсе.
        assertEquals(ItemNoteWriter.Preparation.AlreadySaved(beltPath), writer(api).prepare(belt()))
        assertTrue(api.writes().isEmpty())

        // Другой ролл того же качества: тот же кроп и кроп с другого скриншота.
        val same = save(writer(api), belt(power = 3))
        val other = save(writer(api, "другой кроп"), belt(power = 4))
        assertEquals(1, api.created)
        assertEquals(mapOf(stored to "crop"), api.files)
        for (outcome in listOf(same, other)) {
            assertEquals(ItemImageImport.Stored(stored, false, "![[$icon]]"), outcome.image)
            assertTrue(ItemSaveText.outcome(outcome).contains("Иконка уже была в базе: $stored"))
        }
        assertEquals(4, api.notes.getValue(beltPath).split("![[$icon]]").size - 1)
    }

    @Test
    fun existing_file_is_reused_for_a_new_note() {
        val api = FakeAquilum().apply { files[stored] = "из базы" }
        val outcome = save(writer(api))
        assertEquals(false, outcome.image?.created)
        assertEquals("из базы", api.files[stored])
        assertTrue(api.notes.getValue(beltPath).contains("![[$icon]]"))
    }

    @Test
    fun retry_after_failed_note_reuses_the_file() {
        val api = FakeAquilum().apply { noteError = "сбой" }
        val writer = writer(api)
        val failed = writer.commit(plan(writer)) as ItemNoteWriter.Outcome.Failed
        assertTrue(failed.message.contains(stored))
        api.noteError = null
        assertEquals(false, save(writer).image?.created)
        assertEquals(1, api.created)
    }

    @Test
    fun reused_link_keeps_its_name_and_folder() {
        val custom = example.replace("![[$icon]]", "![[Иконки/моя.png\\|64]]")
        val api = FakeAquilum().apply { notes[beltPath] = custom }
        save(writer(api), belt(power = 9))
        assertEquals(setOf("Иконки/моя.png"), api.files.keys)
        assertEquals(2, api.notes.getValue(beltPath).split("![[Иконки/моя.png\\|64]]").size - 1)
    }

    @Test
    fun only_local_png_links_are_probed() {
        val folders = listOf("Files")
        assertEquals("image 8.png", ItemImageImport.reusedTarget("![142](<Files/image 8.png>)", folders)?.name)
        assertEquals("Files", ItemImageImport.reusedTarget("![](Files/a.png)", folders)?.folder)
        assertEquals("a.png", ItemImageImport.reusedTarget("![[a.png|64]]", folders)?.name)
        for (link in listOf("—", "![](https://x/a.png)", "![[a.svg]]", "![[../a.png]]", "![](img/a.png)", "![[.png]]")) {
            assertNull(link, ItemImageImport.reusedTarget(link, folders))
        }
    }

    @Test
    fun image_failure_stops_before_the_note() {
        for (existing in listOf(null, example)) {
            val api = FakeAquilum().apply {
                existing?.let { notes[beltPath] = it }
                imageError = "Не удалось создать папку для $stored: нет места"
            }
            val writer = writer(api)
            val outcome = writer.commit(plan(writer, belt(power = 9))) as ItemNoteWriter.Outcome.Failed
            assertEquals(listOf("import_image"), api.writes())
            assertEquals(existing, api.notes[beltPath])
            assertTrue(api.calls.none { it.first == "sync_now" })
            val text = ItemSaveText.outcome(outcome)
            assertTrue(text, text.contains("Не удалось сохранить иконку") && text.contains("нет места"))
        }
    }

    @Test
    fun unreadable_source_or_empty_reply_is_a_failure() {
        val api = FakeAquilum()
        val broken = object : ItemImage {
            override fun <T> share(block: (source: String) -> T): T = throw java.io.IOException("нет места в кэше")
        }
        val writer = ItemNoteWriter({ m, a -> api.call(m, a) }, broken)
        assertTrue(writer.commit(plan(writer)) is ItemNoteWriter.Outcome.Failed)
        assertTrue(api.writes().isEmpty())

        val empty = ItemNoteWriter(
            { m, a -> if (m == "import_image") AquilumApi.Response(ok = true, json = "", result = JSONObject()) else api.call(m, a) },
            api.image(),
        )
        assertTrue(empty.commit(plan(empty)) is ItemNoteWriter.Outcome.Failed)
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun write_ban_is_explained_and_writes_nothing() {
        val api = FakeAquilum().apply { allowWrite = false }
        val writer = writer(api)
        val outcome = writer.commit(plan(writer)) as ItemNoteWriter.Outcome.Failed
        assertTrue(outcome.message.contains("Разрешить изменение заметок"))
        assertEquals(listOf("import_image"), api.writes())
        assertTrue(api.files.isEmpty() && api.notes.isEmpty())
    }

    @Test
    fun missing_crop_refuses_a_new_icon() {
        val api = FakeAquilum()
        assertEquals(ItemNoteWriter.Preparation.Refused(ItemImageImport.MISSING_IMAGE), writer(api, null).prepare(belt()))
        api.notes[beltPath] = example
        assertNull(save(writer(api, null), belt(power = 9)).image)
        assertEquals(listOf("update_note"), api.writes())
    }

    @Test
    fun aquilum_without_import_image_writes_only_the_link() {
        val api = FakeAquilum().apply { tools = tools - "import_image" }
        val writer = writer(api)
        assertTrue(ItemSaveText.message(plan(writer)).contains("только ссылка"))
        assertNull(save(writer).image)
        assertEquals(listOf("create_note"), api.writes())
    }

    private fun inventoryApi() = FakeAquilum().apply {
        notes[stash] = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/ligmar/stash-live.md"))
            .bufferedReader().use { it.readText() }
    }

    private fun inventory(api: FakeAquilum, bytes: String = "crop") =
        InventoryWriter({ m, a -> api.call(m, a) }, emptyList(), image = api.image(bytes))

    private fun addPlan(w: InventoryWriter, item: ParsedItem = belt()): InventoryWriter.Plan {
        val prep = w.prepareAdd(item, null)
        assertTrue(prep.toString(), prep is InventoryWriter.Preparation.Ready)
        return (prep as InventoryWriter.Preparation.Ready).plan
    }

    @Test
    fun inventory_add_stores_the_image_once_before_notes() {
        val api = inventoryApi()
        val w = inventory(api)
        val p = addPlan(w)
        assertTrue(api.writes().isEmpty())
        assertTrue(InventoryText.plan(p).contains(icon))
        val outcome = w.commit(p)
        assertTrue(outcome.toString(), outcome.ok)
        assertEquals(listOf("import_image", "create_note", "update_note"), api.writes())
        assertTrue(api.notes.getValue(stash).contains("![[$icon]]"))
        assertTrue(InventoryText.outcome(outcome).contains("Иконка сохранена: $stored"))

        val again = inventory(api, "другой кроп")
        val second = again.commit(addPlan(again, belt(power = 5)))
        assertTrue(second.toString(), second.ok)
        assertEquals(false, second.image?.created)
        assertEquals(1, api.created)
    }

    @Test
    fun inventory_add_uses_the_returned_name_everywhere() {
        val api = inventoryApi().apply { rename = "другое.png" }
        val w = inventory(api)
        val outcome = w.commit(addPlan(w))
        assertTrue(outcome.toString(), outcome.ok)
        assertTrue(api.notes.getValue(beltPath).contains("![[другое.png]]"))
        assertTrue(api.notes.getValue(stash).contains("![[другое.png]]"))
    }

    @Test
    fun inventory_add_stops_when_image_fails() {
        val api = inventoryApi().apply { imageError = "нет права чтения" }
        val before = api.notes.toMap()
        val w = inventory(api)
        val outcome = w.commit(addPlan(w))
        assertFalse(outcome.ok)
        assertEquals(listOf("import_image"), api.writes())
        assertEquals(before, api.notes)
        assertTrue(InventoryText.outcome(outcome).contains("Не удалось сохранить иконку"))
    }
}
