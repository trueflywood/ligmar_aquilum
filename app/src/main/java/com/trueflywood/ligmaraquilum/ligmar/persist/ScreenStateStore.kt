package com.trueflywood.ligmaraquilum.ligmar.persist

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Последнее состояние экранов на диске приложения (`filesDir/screen-state`).
 * Переживает перезапуск; новое распознавание заменяет прежнее.
 */
object ScreenStateStore {
    private const val DIR = "screen-state"
    private const val HOME = "home.json"
    private const val INVENTORY = "inventory.json"
    private const val CHARACTER_STATS = "character-stats.json"
    private const val VERSION = 1

    /** Карточка распознавания без Bitmap: иконка лежит отдельным PNG. */
    data class SavedCard(
        val sourceIds: List<String>,
        val multiFrame: Boolean,
        val item: ParsedItem,
        val recognized: ParsedItem,
        val summary: String,
        val iconFile: String?,
    )

    data class HomeCardState(
        val status: String? = null,
        val added: Boolean = false,
        val review: StatsReview? = null,
    )

    data class HomeState(
        val screenshotIds: List<String>,
        val cards: List<SavedCard>,
        val advice: List<Pair<ParsedItem, AdviceOutcome>>,
        val cardStates: List<HomeCardState>,
    )

    data class InventoryState(
        val status: String?,
        val review: StatsReview?,
    )

    data class CharacterStatsTabState(
        val status: String? = null,
        val review: String? = null,
        val advice: StatsReview? = null,
    )

    fun dir(root: File): File = File(root, DIR)

    // --- Главная ---

    /** Сохраняет распознавание, совет и вырезанные иконки. Прежнее состояние заменяется целиком. */
    fun saveHome(
        root: File,
        screenshotIds: List<String>,
        cards: List<SavedCardInput>,
        advice: List<Pair<ParsedItem, AdviceOutcome>>,
        cardStates: List<HomeCardState>,
    ) {
        val dir = dir(root).apply { mkdirs() }
        val icons = File(dir, "icons-new").apply { deleteRecursively(); mkdirs() }
        val saved = cards.mapIndexed { index, c ->
            val name = c.icon?.takeIf { !it.isRecycled }?.let { bmp ->
                val file = File(icons, "icon-$index.png")
                runCatching { file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                    .getOrNull()?.takeIf { it }?.let { file.name }
            }
            SavedCard(c.sourceIds, c.multiFrame, c.item, c.recognized, c.summary, name)
        }
        val json = JSONObject()
            .put("version", VERSION)
            .put("screenshotIds", JSONArray(screenshotIds))
            .put(
                "cards",
                JSONArray(
                    saved.map { c ->
                        JSONObject()
                            .put("sourceIds", JSONArray(c.sourceIds))
                            .put("multiFrame", c.multiFrame)
                            .put("item", PersistJson.item(c.item))
                            .put("recognized", PersistJson.item(c.recognized))
                            .put("summary", c.summary)
                            .putOpt("iconFile", c.iconFile)
                    },
                ),
            )
            .put(
                "advice",
                JSONArray(
                    advice.map { (item, outcome) ->
                        JSONObject().put("item", PersistJson.item(item)).put("outcome", PersistJson.outcome(outcome))
                    },
                ),
            )
            .put("cardStates", JSONArray(cardStates.map(::cardState)))
        write(File(dir, HOME), json)
        val target = File(dir, "icons")
        target.deleteRecursively()
        icons.renameTo(target)
    }

    class SavedCardInput(
        val sourceIds: List<String>,
        val multiFrame: Boolean,
        val item: ParsedItem,
        val recognized: ParsedItem,
        val summary: String,
        val icon: Bitmap?,
    )

    /** Обновляет только статусы карточек, если сохранено распознавание тех же скриншотов. */
    fun saveHomeCardStates(root: File, screenshotIds: List<String>, cardStates: List<HomeCardState>) {
        val file = File(dir(root), HOME)
        val json = read(file) ?: return
        if (json.strings("screenshotIds") != screenshotIds) return
        json.put("cardStates", JSONArray(cardStates.map(::cardState)))
        write(file, json)
    }

    fun loadHome(root: File): HomeState? {
        val json = read(File(dir(root), HOME)) ?: return null
        return runCatching {
            HomeState(
                screenshotIds = json.strings("screenshotIds"),
                cards = json.objects("cards").map { c ->
                    SavedCard(
                        sourceIds = c.strings("sourceIds"),
                        multiFrame = c.optBoolean("multiFrame"),
                        item = PersistJson.item(c.getJSONObject("item")),
                        recognized = c.optJSONObject("recognized")?.let(PersistJson::item)
                            ?: PersistJson.item(c.getJSONObject("item")),
                        summary = c.optString("summary"),
                        iconFile = if (c.has("iconFile") && !c.isNull("iconFile")) c.getString("iconFile") else null,
                    )
                },
                advice = json.objects("advice").map {
                    PersistJson.item(it.getJSONObject("item")) to PersistJson.outcome(it.getJSONObject("outcome"))
                },
                cardStates = json.objects("cardStates").map { s ->
                    HomeCardState(
                        status = s.optStringOrNull("status"),
                        added = s.optBoolean("added"),
                        review = s.optJSONObject("review")?.let(PersistJson::review),
                    )
                },
            )
        }.getOrNull()
    }

    fun loadIcon(root: File, name: String): Bitmap? {
        val file = File(File(dir(root), "icons"), name)
        if (!file.isFile || file.parentFile?.name != "icons" || name.contains('/')) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    fun clearHome(root: File) {
        val dir = dir(root)
        File(dir, HOME).delete()
        File(dir, "icons").deleteRecursively()
        File(dir, "icons-new").deleteRecursively()
    }

    // --- Инвентарь ---

    fun saveInventory(root: File, state: InventoryState) {
        if (state.status.isNullOrBlank() && state.review == null) {
            File(dir(root), INVENTORY).delete()
            return
        }
        write(
            File(dir(root), INVENTORY),
            JSONObject()
                .put("version", VERSION)
                .putOpt("status", state.status?.takeIf { it.isNotBlank() })
                .putOpt("review", state.review?.let(PersistJson::review)),
        )
    }

    fun loadInventory(root: File): InventoryState? {
        val json = read(File(dir(root), INVENTORY)) ?: return null
        return runCatching {
            InventoryState(json.optStringOrNull("status"), json.optJSONObject("review")?.let(PersistJson::review))
        }.getOrNull()
    }

    // --- Характеристики персонажей ---

    fun saveCharacterStats(root: File, tabs: Map<String, CharacterStatsTabState>) {
        val kept = tabs.filterValues { !it.status.isNullOrBlank() || !it.review.isNullOrBlank() || it.advice != null }
        if (kept.isEmpty()) {
            File(dir(root), CHARACTER_STATS).delete()
            return
        }
        val obj = JSONObject()
        for ((role, s) in kept) {
            obj.put(
                role,
                JSONObject()
                    .putOpt("status", s.status?.takeIf { it.isNotBlank() })
                    .putOpt("review", s.review?.takeIf { it.isNotBlank() })
                    .putOpt("advice", s.advice?.let(PersistJson::review)),
            )
        }
        write(File(dir(root), CHARACTER_STATS), JSONObject().put("version", VERSION).put("tabs", obj))
    }

    fun loadCharacterStats(root: File): Map<String, CharacterStatsTabState> {
        val tabs = read(File(dir(root), CHARACTER_STATS))?.optJSONObject("tabs") ?: return emptyMap()
        return runCatching {
            tabs.keys().asSequence().associateWith { key ->
                val s = tabs.getJSONObject(key)
                CharacterStatsTabState(
                    status = s.optStringOrNull("status"),
                    review = s.optStringOrNull("review"),
                    advice = s.optJSONObject("advice")?.let(PersistJson::review),
                )
            }
        }.getOrDefault(emptyMap())
    }

    private fun cardState(s: HomeCardState): JSONObject = JSONObject()
        .putOpt("status", s.status?.takeIf { it.isNotBlank() })
        .put("added", s.added)
        .putOpt("review", s.review?.let(PersistJson::review))

    /** Запись через временный файл: прерванная запись не портит прежнее состояние. */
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

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.strings(key: String): List<String> =
        optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

    private fun JSONObject.objects(key: String): List<JSONObject> =
        optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
}
