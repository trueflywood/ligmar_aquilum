package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.CharacterRole
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterStatsWriterTest {
    private val warriorPath = "Ligmar Online/Персонажи/Воин.md"
    private val guardianPath = "Ligmar Online/Персонажи/Страж.md"
    private val warrior = fixture("fixtures/ligmar/warrior-fists.md")
    private val guardian = fixture("fixtures/ligmar/guardian.md")

    private class FakeAquilum : CharacterStatsWriter.Transport {
        val notes = linkedMapOf<String, String>()
        val calls = mutableListOf<Pair<String, JSONObject>>()
        var allowWrite = true
        var modes = listOf("append", "findReplace")

        fun writes() = calls.filter { it.first == "update_note" }

        override fun call(method: String, arguments: JSONObject): AquilumApi.Response {
            calls += method to JSONObject(arguments.toString())
            return when (method) {
                "list_tools" -> ok(
                    JSONObject().put(
                        "tools",
                        JSONArray(
                            listOf("list_notes", "read_note", "update_note", "sync_now").map { name ->
                                JSONObject().put("name", name).put(
                                    "inputSchema",
                                    JSONObject().put(
                                        "properties",
                                        JSONObject().put("mode", JSONObject().put("enum", JSONArray(modes))),
                                    ),
                                )
                            },
                        ),
                    ),
                )
                "list_notes" -> {
                    val folder = arguments.getString("folder")
                    ok(JSONObject().put("notes", JSONArray(notes.keys.filter { it.startsWith("$folder/") })))
                }
                "read_note" -> {
                    val path = arguments.getString("note")
                    val text = notes[path] ?: return fail("Заметка не найдена: $path")
                    val offset = arguments.getInt("offset")
                    val end = minOf(text.length, offset + 500)
                    val more = end < text.length
                    ok(
                        JSONObject().put("path", path).put("content", text.substring(offset, end))
                            .put("truncated", more)
                            .put("nextOffset", if (more) end else JSONObject.NULL),
                    )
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
                "sync_now" -> ok(JSONObject().put("finished", true))
                else -> fail("Неизвестный инструмент: $method")
            }
        }

        private fun ok(result: JSONObject) = AquilumApi.Response(ok = true, json = "", result = result)
        private fun fail(error: String) = AquilumApi.Response(ok = false, json = "", error = error)
    }

    private fun base() = FakeAquilum().apply {
        notes[warriorPath] = warrior
        notes[guardianPath] = guardian
        notes["Ligmar Online/Персонажи/Маг(PvE).md"] = warrior
    }

    private fun card(writer: CharacterStatsWriter, path: String) =
        writer.loadCard(path) as CharacterStatsWriter.Loaded.Card

    private fun plan(writer: CharacterStatsWriter, path: String, wanted: Map<CharacterStat, Int>) =
        (writer.prepare("Воин", path, card(writer, path).fields.values, wanted) as CharacterStatsWriter.Preparation.Ready).plan

    @Test
    fun reads_level_and_value_column() {
        val writer = CharacterStatsWriter(base())
        assertEquals(
            mapOf(
                CharacterStat.LEVEL to 24,
                CharacterStat.STRENGTH to 74,
                CharacterStat.AGILITY to 47,
                CharacterStat.VITALITY to 9,
                CharacterStat.INTELLECT to 5,
            ),
            card(writer, warriorPath).fields.values,
        )
        assertEquals(16, card(writer, guardianPath).fields.value(CharacterStat.LEVEL))
        assertEquals(50, card(writer, guardianPath).fields.value(CharacterStat.VITALITY))
    }

    @Test
    fun writes_only_after_commit_and_only_requested_numbers() {
        val api = base()
        val writer = CharacterStatsWriter(api)
        val plan = plan(writer, warriorPath, mapOf(CharacterStat.LEVEL to 25, CharacterStat.AGILITY to 50))
        assertTrue(api.writes().isEmpty())
        val message = CharacterStatsText.message(plan)
        assertTrue(message.contains("Уровень: 24 → 25"))
        assertTrue(message.contains("Ловкость: 47 → 50"))
        assertFalse(message.contains("Сила"))

        val saved = writer.commit(plan) as CharacterStatsWriter.Outcome.Saved
        assertEquals(ItemNoteWriter.Sync.Done, saved.sync)
        val args = api.writes().single().second
        assertEquals("findReplace", args.getString("mode"))
        assertFalse(args.getBoolean("open"))
        assertEquals("sync_now", api.calls.last().first)

        val updated = api.notes.getValue(warriorPath)
        assertEquals(
            warrior.replace("## Уровень: 24", "## Уровень: 25").replace("| Ловкость | 47 | 1 |", "| Ловкость | 50 | 1 |"),
            updated,
        )
        val advice = CharacterCardParser.parse(updated, warriorPath)
        assertEquals(25, advice.level)
        assertEquals(51, advice.stats.totalOrBase("Ловкость"))
    }

    @Test
    fun single_stat_replaces_only_its_row_and_keeps_crlf() {
        val crlf = guardian.replace("\n", "\r\n")
        val edit = CharacterStatsFormat.edit(crlf, guardianPath, mapOf(CharacterStat.STRENGTH to 21))
            as CharacterStatsFormat.Edit.Replace
        assertEquals("| Сила | 20 | 0 |", edit.find)
        assertEquals("| Сила | 21 | 0 |", edit.replacement)
    }

    @Test
    fun unsupported_formats_are_not_editable() {
        val legacy = CharacterStatsFormat.read(fixture("fixtures/ligmar/warrior.md"), warriorPath)
            as CharacterStatsFormat.Reading.Ok
        assertEquals(mapOf(CharacterStat.LEVEL to 47), legacy.fields.values)

        assertTrue(CharacterStatsFormat.read("# Описание\nУровень: 5", warriorPath) is CharacterStatsFormat.Reading.Unsupported)

        val odd = warrior.replace("| Сила | 74 | 0 |", "| Сила | 74+2 | 0 |")
        val fields = (CharacterStatsFormat.read(odd, warriorPath) as CharacterStatsFormat.Reading.Ok).fields
        assertEquals(null, fields.value(CharacterStat.STRENGTH))
        assertEquals(47, fields.value(CharacterStat.AGILITY))
        assertTrue(
            CharacterStatsFormat.edit(odd, warriorPath, mapOf(CharacterStat.STRENGTH to 80))
                is CharacterStatsFormat.Edit.Unsupported,
        )

        val twice = warrior.replace("## Уровень: 24", "## Уровень: 24\nУровень: 30")
        val level = (CharacterStatsFormat.read(twice, warriorPath) as CharacterStatsFormat.Reading.Ok).fields
        assertEquals(null, level.value(CharacterStat.LEVEL))

        val shadowed = "Уровень: 3\n$warrior"
        val shadow = (CharacterStatsFormat.read(shadowed, warriorPath) as CharacterStatsFormat.Reading.Ok).fields
        assertEquals(null, shadow.value(CharacterStat.LEVEL))
    }

    @Test
    fun write_ban_stale_card_and_missing_mode_stop_saving() {
        val api = base()
        val writer = CharacterStatsWriter(api)
        val plan = plan(writer, warriorPath, mapOf(CharacterStat.INTELLECT to 6))

        api.allowWrite = false
        val banned = writer.commit(plan) as CharacterStatsWriter.Outcome.Failed
        assertTrue(banned.message.contains("Разрешить изменение заметок"))
        assertEquals(warrior, api.notes[warriorPath])

        api.allowWrite = true
        api.calls.clear()
        api.notes[warriorPath] = warrior.replace("| Интеллект | 5 |", "| Интеллект | 7 |")
        val stale = writer.commit(plan) as CharacterStatsWriter.Outcome.Failed
        assertTrue(stale.stale)
        assertTrue(api.writes().isEmpty())

        api.notes[warriorPath] = warrior
        api.modes = listOf("replace")
        assertTrue(writer.commit(plan) is CharacterStatsWriter.Outcome.Failed)
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun tabs_use_the_same_cards_as_advice() {
        val api = base()
        val writer = CharacterStatsWriter(api)

        val fromFolder = writer.load(CharacterRole.entries.associateWith { "" })
        assertEquals(CharacterRole.entries, fromFolder.keys.toList())
        assertEquals("Ligmar Online/Персонажи/Маг(PvE).md", (fromFolder[CharacterRole.MAGE] as CharacterStatsWriter.Loaded.Card).path)
        assertTrue(fromFolder[CharacterRole.PRIEST] is CharacterStatsWriter.Loaded.Unavailable)

        val configured = writer.load(mapOf(CharacterRole.WARRIOR to guardianPath))
        assertEquals(guardianPath, (configured[CharacterRole.WARRIOR] as CharacterStatsWriter.Loaded.Card).path)
        assertTrue(configured[CharacterRole.GUARDIAN] is CharacterStatsWriter.Loaded.Unavailable)
        assertTrue(api.writes().isEmpty())
    }

    @Test
    fun draft_steps_and_validates_input() {
        val draft = CharacterStatsDraft(card(CharacterStatsWriter(base()), warriorPath))
        assertFalse(draft.canSave)
        draft.step(CharacterStat.LEVEL, 1)
        assertEquals(25, draft.value(CharacterStat.LEVEL))
        assertTrue(draft.canSave)

        draft.type(CharacterStat.STRENGTH, "")
        assertFalse(draft.canSave)
        draft.type(CharacterStat.STRENGTH, "80")
        assertEquals(80, draft.value(CharacterStat.STRENGTH))
        assertTrue(draft.canSave)

        draft.type(CharacterStat.LEVEL, "0")
        assertTrue(draft.isInvalid(CharacterStat.LEVEL))
        draft.reset()
        assertEquals(draft.original, draft.values)
        assertFalse(draft.canSave)
    }

    @Test
    fun total_adds_gear_bonus_and_follows_edits_without_being_written() {
        val api = base()
        val writer = CharacterStatsWriter(api)
        val draft = CharacterStatsDraft(card(writer, warriorPath))
        assertEquals(null, draft.total(CharacterStat.LEVEL))
        assertEquals(74, draft.total(CharacterStat.STRENGTH))
        assertEquals(48, draft.total(CharacterStat.AGILITY))
        assertEquals(14, draft.total(CharacterStat.VITALITY))
        assertEquals(5, draft.total(CharacterStat.INTELLECT))

        draft.step(CharacterStat.VITALITY, 1)
        assertEquals(15, draft.total(CharacterStat.VITALITY))
        draft.step(CharacterStat.AGILITY, -1)
        assertEquals(47, draft.total(CharacterStat.AGILITY))
        draft.type(CharacterStat.VITALITY, "20")
        assertEquals(25, draft.total(CharacterStat.VITALITY))

        val plan = (writer.prepare("Воин", warriorPath, draft.original, draft.values) as CharacterStatsWriter.Preparation.Ready).plan
        writer.commit(plan)
        val updated = api.notes.getValue(warriorPath)
        assertEquals(
            warrior.replace("| Ловкость | 47 | 1 |", "| Ловкость | 46 | 1 |")
                .replace("| Живучесть | 9 | 5 |", "| Живучесть | 20 | 5 |"),
            updated,
        )
        val advice = CharacterCardParser.parse(updated, warriorPath)
        assertEquals(draft.total(CharacterStat.VITALITY), advice.stats.totalOrBase("Живучесть"))
    }

    @Test
    fun total_without_bonus_column_equals_value() {
        val note = """
            # Текущее состояние
            ## Уровень: 10
            ## Характеристики
            | Характеристика | Значение |
            | --- | --- |
            | Сила | 30 |
        """.trimIndent()
        val api = FakeAquilum().apply { notes[warriorPath] = note }
        val draft = CharacterStatsDraft(card(CharacterStatsWriter(api), warriorPath))
        assertEquals(30, draft.total(CharacterStat.STRENGTH))
        assertEquals(null, draft.total(CharacterStat.AGILITY))
    }

    private fun fixture(path: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream(path)).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
