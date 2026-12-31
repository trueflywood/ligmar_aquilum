package com.trueflywood.ligmaraquilum.ligmar.persist

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshot
import com.trueflywood.ligmaraquilum.ligmar.advice.BlueprintRef
import com.trueflywood.ligmaraquilum.ligmar.advice.PeerNoteTrace
import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.model.StatLine
import com.trueflywood.ligmaraquilum.ligmar.model.Stats
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Снимок карточек, тайника и чертежей. Переживает перезапуск вместе с screen-state. */
object AdviceSnapshotStore {
    private const val FILE = "advice-snapshot.json"
    private const val VERSION = 1

    fun save(root: File, snapshot: AdviceSnapshot) {
        val notes = JSONObject()
        for ((path, text) in snapshot.notes) notes.put(path, text)
        val json = JSONObject()
            .put("version", VERSION)
            .put("characterPaths", JSONArray(snapshot.characterPaths))
            .put("stashPath", snapshot.stashPath)
            .put("context", context(snapshot.context))
            .put("notes", notes)
        write(File(ScreenStateStore.dir(root).apply { mkdirs() }, FILE), json)
    }

    fun load(root: File): AdviceSnapshot? {
        val json = read(File(ScreenStateStore.dir(root), FILE)) ?: return null
        return runCatching {
            val notesJson = json.optJSONObject("notes") ?: JSONObject()
            val notes = notesJson.keys().asSequence().associateWith { notesJson.getString(it) }
            AdviceSnapshot(
                characterPaths = json.strings("characterPaths"),
                stashPath = json.optString("stashPath"),
                context = context(json.getJSONObject("context")),
                notes = notes,
            )
        }.getOrNull()
    }

    fun clear(root: File) {
        File(ScreenStateStore.dir(root), FILE).delete()
    }

    private fun context(c: AdviceContext): JSONObject = JSONObject()
        .put("characters", JSONArray(c.characters.map(::card)))
        .put("stash", stash(c.stash))
        .put("blueprints", JSONArray(c.blueprints.map(::blueprint)))
        .put("peerNoteTraces", JSONArray(c.peerNoteTraces.map(::trace)))

    private fun context(o: JSONObject) = AdviceContext(
        characters = o.objects("characters").map(::card),
        stash = stash(o.getJSONObject("stash")),
        blueprints = o.objects("blueprints").map(::blueprint),
        peerNoteTraces = o.objects("peerNoteTraces").map(::trace),
    )

    private fun card(c: CharacterCard): JSONObject = JSONObject()
        .put("name", c.name)
        .put("notePath", c.notePath)
        .putOpt("role", c.role)
        .putOpt("level", c.level)
        .putOpt("recommendedBuild", c.recommendedBuild)
        .put("stats", JSONArray(c.stats.lines.map(::statLine)))
        .put("equipped", JSONArray(c.equipped.map(::equipped)))
        .put("backpack", JSONArray(c.backpack.map(::backpack)))
        .putOpt("backpackCapacity", c.backpackCapacity)
        .putOpt("backpackUsed", c.backpackUsed)
        .putOpt("descriptionExcerpt", c.descriptionExcerpt)

    private fun card(o: JSONObject) = CharacterCard(
        name = o.optString("name"),
        notePath = o.optString("notePath"),
        role = o.str("role"),
        level = o.int("level"),
        recommendedBuild = o.str("recommendedBuild"),
        stats = Stats(o.objects("stats").map(::statLine)),
        equipped = o.objects("equipped").map(::equipped),
        backpack = o.objects("backpack").map(::backpack),
        backpackCapacity = o.int("backpackCapacity"),
        backpackUsed = o.int("backpackUsed"),
        descriptionExcerpt = o.str("descriptionExcerpt"),
    )

    private fun statLine(s: StatLine): JSONObject = JSONObject()
        .put("name", s.name)
        .putOpt("base", s.base)
        .putOpt("fromGear", s.fromGear)
        .putOpt("total", s.total)

    private fun statLine(o: JSONObject) = StatLine(
        name = o.optString("name"),
        base = o.int("base"),
        fromGear = o.int("fromGear"),
        total = o.int("total"),
    )

    private fun equipped(i: EquippedItem): JSONObject = JSONObject()
        .put("slot", i.slot.name)
        .put("name", i.name)
        .put("quality", i.quality.name)
        .put("rank", i.rank.name)
        .put("socketsTotal", i.sockets.total)
        .put("socketsEmpty", i.sockets.empty)
        .put("raw", raw(i.raw))
        .putOpt("power", i.power)
        .putOpt("enchant", i.enchant)
        .put("stats", JSONArray(i.stats.map(PersistJson::statJson)))

    private fun equipped(o: JSONObject) = EquippedItem(
        slot = enum(o.str("slot"), Slot.UNKNOWN),
        name = o.optString("name"),
        quality = enum(o.str("quality"), ItemQuality.UNKNOWN),
        rank = enum(o.str("rank"), ItemRank.UNKNOWN),
        sockets = GemSockets.of(o.optInt("socketsTotal"), o.optInt("socketsEmpty")),
        raw = raw(o.optJSONObject("raw")),
        power = o.int("power"),
        enchant = o.int("enchant"),
        stats = o.objects("stats").map(PersistJson::statFromJson),
    )

    private fun backpack(i: BackpackItem): JSONObject = JSONObject()
        .put("name", i.name)
        .put("quality", i.quality.name)
        .put("rank", i.rank.name)
        .put("quantity", i.quantity)
        .put("socketsTotal", i.sockets.total)
        .put("socketsEmpty", i.sockets.empty)
        .putOpt("slotHint", i.slotHint?.name)
        .putOpt("reqLevel", i.reqLevel)
        .putOpt("itemType", i.itemType)
        .put("raw", raw(i.raw))
        .put("stats", JSONArray(i.stats.map(PersistJson::statJson)))
        .putOpt("power", i.power)
        .putOpt("enchant", i.enchant)

    private fun backpack(o: JSONObject) = BackpackItem(
        name = o.optString("name"),
        quality = enum(o.str("quality"), ItemQuality.UNKNOWN),
        rank = enum(o.str("rank"), ItemRank.UNKNOWN),
        quantity = o.optInt("quantity", 1),
        sockets = GemSockets.of(o.optInt("socketsTotal"), o.optInt("socketsEmpty")),
        slotHint = o.str("slotHint")?.let { enum(it, Slot.UNKNOWN) },
        reqLevel = o.int("reqLevel"),
        itemType = o.str("itemType"),
        raw = raw(o.optJSONObject("raw")),
        stats = o.objects("stats").map(PersistJson::statFromJson),
        power = o.int("power"),
        enchant = o.int("enchant"),
    )

    private fun stash(s: Stash): JSONObject = JSONObject()
        .put("notePath", s.notePath)
        .put("items", JSONArray(s.items.map(::stashItem)))
        .put("noteFound", s.noteFound)
        .put("tableName", s.tableName)

    private fun stash(o: JSONObject) = Stash(
        notePath = o.optString("notePath"),
        items = o.objects("items").map(::stashItem),
        noteFound = o.optBoolean("noteFound", true),
        tableName = o.optString("tableName"),
    )

    private fun stashItem(i: StashItem): JSONObject = JSONObject()
        .put("name", i.name)
        .put("quality", i.quality.name)
        .put("rank", i.rank.name)
        .put("quantity", i.quantity)
        .put("socketsTotal", i.sockets.total)
        .put("socketsEmpty", i.sockets.empty)
        .putOpt("slotHint", i.slotHint?.name)
        .putOpt("reqLevel", i.reqLevel)
        .putOpt("itemType", i.itemType)
        .put("raw", raw(i.raw))
        .put("stats", JSONArray(i.stats.map(PersistJson::statJson)))
        .putOpt("power", i.power)
        .putOpt("enchant", i.enchant)

    private fun stashItem(o: JSONObject) = StashItem(
        name = o.optString("name"),
        quality = enum(o.str("quality"), ItemQuality.UNKNOWN),
        rank = enum(o.str("rank"), ItemRank.UNKNOWN),
        quantity = o.optInt("quantity", 1),
        sockets = GemSockets.of(o.optInt("socketsTotal"), o.optInt("socketsEmpty")),
        slotHint = o.str("slotHint")?.let { enum(it, Slot.UNKNOWN) },
        reqLevel = o.int("reqLevel"),
        itemType = o.str("itemType"),
        raw = raw(o.optJSONObject("raw")),
        stats = o.objects("stats").map(PersistJson::statFromJson),
        power = o.int("power"),
        enchant = o.int("enchant"),
    )

    private fun blueprint(b: BlueprintRef): JSONObject = JSONObject()
        .put("name", b.name)
        .put("notePath", b.notePath)
        .put("closed", b.closed)
        .putOpt("relatedItemHint", b.relatedItemHint)
        .put("recordedAffixes", JSONArray(b.recordedAffixes))

    private fun blueprint(o: JSONObject) = BlueprintRef(
        name = o.optString("name"),
        notePath = o.optString("notePath"),
        closed = o.optBoolean("closed"),
        relatedItemHint = o.str("relatedItemHint"),
        recordedAffixes = o.strings("recordedAffixes"),
    )

    private fun trace(t: PeerNoteTrace): JSONObject = JSONObject()
        .put("place", t.place)
        .putOpt("characterName", t.characterName)
        .put("itemName", t.itemName)
        .put("quality", t.quality.name)
        .put("rank", t.rank.name)
        .put("noteFound", t.noteFound)
        .putOpt("notePath", t.notePath)
        .put("noteQuality", t.noteQuality.name)
        .put("noteTier", t.noteTier.name)
        .put("noteHasStatsTable", t.noteHasStatsTable)
        .putOpt("qualityTierMatch", t.qualityTierMatch)
        .putOpt("appliedPower", t.appliedPower)
        .put("appliedStats", JSONArray(t.appliedStats.map(PersistJson::statJson)))
        .putOpt("emptyStatsReason", t.emptyStatsReason?.name)
        .putOpt("noteParsedPower", t.noteParsedPower)
        .put("noteParsedStatCount", t.noteParsedStatCount)
        .put("noteMarkdown", t.noteMarkdown)
        .putOpt("noteFrontmatter", t.noteFrontmatter)

    private fun trace(o: JSONObject) = PeerNoteTrace(
        place = o.optString("place"),
        characterName = o.str("characterName"),
        itemName = o.optString("itemName"),
        quality = enum(o.str("quality"), ItemQuality.UNKNOWN),
        rank = enum(o.str("rank"), ItemRank.UNKNOWN),
        noteFound = o.optBoolean("noteFound"),
        notePath = o.str("notePath"),
        noteQuality = enum(o.str("noteQuality"), ItemQuality.UNKNOWN),
        noteTier = enum(o.str("noteTier"), ItemRank.UNKNOWN),
        noteHasStatsTable = o.optBoolean("noteHasStatsTable"),
        qualityTierMatch = if (o.has("qualityTierMatch") && !o.isNull("qualityTierMatch")) o.getBoolean("qualityTierMatch") else null,
        appliedPower = o.int("appliedPower"),
        appliedStats = o.objects("appliedStats").map(PersistJson::statFromJson),
        emptyStatsReason = o.str("emptyStatsReason")?.let { enum(it, PeerNoteTrace.EmptyStatsReason.NOTE_MISSING) },
        noteParsedPower = o.int("noteParsedPower"),
        noteParsedStatCount = o.optInt("noteParsedStatCount"),
        noteMarkdown = o.optString("noteMarkdown"),
        noteFrontmatter = o.str("noteFrontmatter"),
    )

    private fun raw(map: Map<String, String>): JSONObject {
        val o = JSONObject()
        for ((k, v) in map) o.put(k, v)
        return o
    }

    private fun raw(o: JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        return o.keys().asSequence().associateWith { o.optString(it) }
    }

    private fun write(file: File, json: JSONObject) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(json.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun read(file: File): JSONObject? {
        if (!file.isFile) return null
        val json = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        return json.takeIf { it.optInt("version") == VERSION }
    }

    private inline fun <reified E : Enum<E>> enum(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    private fun JSONObject.str(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.int(key: String): Int? =
        if (has(key) && !isNull(key)) getInt(key) else null

    private fun JSONObject.strings(key: String): List<String> =
        optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

    private fun JSONObject.objects(key: String): List<JSONObject> =
        optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
}
