package com.trueflywood.ligmaraquilum.ligmar

import com.trueflywood.ligmaraquilum.AdvisorSettings
import com.trueflywood.ligmaraquilum.AquilumApi
import com.trueflywood.ligmaraquilum.CharacterRole
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshot
import com.trueflywood.ligmaraquilum.ligmar.advice.BlueprintRef
import com.trueflywood.ligmaraquilum.ligmar.advice.PeerNoteTrace
import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ItemType
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.parse.BlueprintNoteParser
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.json.JSONObject

/**
 * Чтение доменных сущностей Ligmar Online из Aquilum.
 * Парсинг — детерминированный; факты только из заметок.
 */
class LigmarRepository(
    private val api: AquilumApi,
) {
    data class CharacterRef(
        val name: String,
        val notePath: String,
    )

    data class ItemNoteRef(
        val name: String,
        val notePath: String,
        val score: Int,
    )

    data class Enrichment(
        val item: ParsedItem,
        val matched: Boolean,
        val notePath: String? = null,
        val error: String? = null,
    )

    data class Result<T>(
        val value: T? = null,
        val error: String? = null,
        val rawOk: Boolean = error == null,
    )

    fun listCharacters(): Result<List<CharacterRef>> {
        val response = api.listNotes(folder = CHARACTERS_FOLDER, limit = 200)
        if (!response.ok) {
            return Result(error = response.error ?: "list_notes failed")
        }
        val paths = api.parseNotePaths(response)
            .filter { it.endsWith(".md", ignoreCase = true) }
            .sorted()
        val refs = paths.map { path ->
            CharacterRef(
                name = path.substringAfterLast('/').removeSuffix(".md"),
                notePath = path,
            )
        }
        return Result(value = refs)
    }

    fun loadCharacterCard(notePath: String): Result<CharacterCard> {
        val markdown = readMarkdown(notePath) ?: return Result(
            error = "Не удалось прочитать $notePath",
        )
        val name = notePath.substringAfterLast('/').removeSuffix(".md")
        return Result(
            value = CharacterCardParser.parse(
                markdown = markdown,
                notePath = notePath,
                fallbackName = name,
            ),
        )
    }

    fun loadCharacterCard(role: CharacterRole, contextPath: String? = null): Result<CharacterCard> {
        val path = contextPath
            ?.takeIf { it.isNotBlank() }
            ?: defaultCharacterPath(role)
        return loadCharacterCard(path)
    }

    fun loadStash(notePath: String? = null): Result<Stash> {
        val path = notePath?.takeIf { it.isNotBlank() } ?: DEFAULT_STASH_NOTE
        val markdown = readMarkdown(path) ?: return Result(
            error = "Не удалось прочитать $path",
        )
        return Result(value = StashParser.parse(markdown, path))
    }

    /** Узкое чтение заметки предмета/чертежа (лимит IPC 512 КБ). */
    fun readItemOrBlueprintNote(notePath: String, heading: String? = null): Result<String> {
        val markdown = readMarkdown(notePath, heading) ?: return Result(
            error = "Не удалось прочитать $notePath",
        )
        return Result(value = markdown)
    }

    /**
     * Снимок для советника: все персонажи + тайник + заметки Библиотеки (чертежи).
     * Ошибки отдельных заметок пропускаются; пустой список — не фатален.
     */
    fun loadAdviceContext(
        stashNotePath: String? = null,
        characterNotePaths: List<String> = emptyList(),
    ): Result<AdviceContext> {
        val loaded = loadAdviceSnapshot(stashNotePath, characterNotePaths)
        return Result(value = loaded.value?.context, error = loaded.error)
    }

    /**
     * Тот же снимок, что [loadAdviceContext], плюс сырой текст карточек и тайника.
     * Экраны характеристик и инвентаря показывают его без повторного чтения.
     */
    fun loadAdviceSnapshot(
        stashNotePath: String? = null,
        characterNotePaths: List<String> = emptyList(),
    ): Result<AdviceSnapshot> {
        val notes = LinkedHashMap<String, String>()
        val characters = mutableListOf<CharacterCard>()
        val configured = characterNotePaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val paths = if (configured.isNotEmpty()) {
            configured
        } else {
            val charList = listCharacters()
            if (!charList.rawOk && charList.value.isNullOrEmpty()) {
                return Result(error = charList.error ?: "Не удалось получить список персонажей")
            }
            charList.value.orEmpty().map { it.notePath }
        }
        for (path in paths) {
            val markdown = readMarkdown(path) ?: continue
            notes[path] = markdown
            val name = path.substringAfterLast('/').removeSuffix(".md")
            characters += CharacterCardParser.parse(markdown, path, name)
        }
        if (configured.isNotEmpty() && characters.isEmpty()) {
            return Result(error = "Не удалось прочитать заметки персонажей из Настроек")
        }

        val stashPath = stashNotePath?.takeIf { it.isNotBlank() } ?: DEFAULT_STASH_NOTE
        val stashMarkdown = readMarkdown(stashPath)
        val stash = if (stashMarkdown != null) {
            notes[stashPath] = stashMarkdown
            StashParser.parse(stashMarkdown, stashPath)
        } else {
            Stash(notePath = stashPath, noteFound = false)
        }

        val blueprints = loadLibraryBlueprints().value.orEmpty()
        val context = enrichReservePeers(
            AdviceContext(
                characters = characters,
                stash = stash,
                blueprints = blueprints,
            ),
        )
        return Result(
            value = AdviceSnapshot(
                characterPaths = paths,
                stashPath = stashPath,
                context = context,
                notes = notes,
            ),
        )
    }

    /** Одна карточка для ручного обновления снимка. */
    fun readNoteMarkdown(notePath: String): Result<String> {
        val markdown = readMarkdown(notePath) ?: return Result(error = "Не удалось прочитать $notePath")
        return Result(value = markdown)
    }

    /**
     * Рюкзак/тайник часто без req-уровня и типа: добираем из заметок `Предметы/`.
     * Мощь и характеристики надетого и рюкзака — только со страницы персонажа
     * («Надетое» / «Рюкзак»). Каталог вариантов `Предметы/` не подменяет этот ролл.
     * Статы тайника — из таблицы заметки, выбранной в поле «Тайник». Каталог их не подменяет.
     * Колонка «Уровень» таблицы — тир, не требование персонажа.
     */
    fun enrichReservePeers(context: AdviceContext): AdviceContext {
        data class NoteLookup(
            val foundPath: String?,
            val note: ItemNoteParser.ItemNote?,
        )

        val cache = HashMap<String, NoteLookup>()
        val traces = ArrayList<PeerNoteTrace>()

        fun lookup(name: String): NoteLookup {
            val key = ParsedItemEnricher.normalizeName(name) ?: return NoteLookup(null, null)
            cache[key]?.let { return it }
            val found = findItemNoteByName(name).value
            val note = found?.notePath?.let { loadItemNote(it).value }
            val matched = note?.takeIf {
                ParsedItemEnricher.namesMatch(name, it.name) ||
                    ParsedItemEnricher.namesMatch(name, found.name)
            }
            val result = NoteLookup(foundPath = found?.notePath, note = matched)
            cache[key] = result
            return result
        }

        fun noteFor(name: String): ItemNoteParser.ItemNote? = lookup(name).note

        fun record(
            place: String,
            characterName: String?,
            itemName: String,
            quality: ItemQuality,
            rank: ItemRank,
            appliedPower: Int?,
            appliedStats: List<ParsedStat>,
            statsAlreadyOnItem: Boolean,
        ) {
            val found = lookup(itemName)
            traces += PeerNoteTrace.lookup(
                place = place,
                characterName = characterName,
                itemName = itemName,
                quality = quality,
                rank = rank,
                noteFound = found.note != null,
                notePath = found.foundPath,
                note = found.note,
                appliedPower = appliedPower,
                appliedStats = appliedStats,
                statsAlreadyOnItem = statsAlreadyOnItem,
            )
        }

        fun fillBackpack(characterName: String, item: BackpackItem): BackpackItem {
            if (isNonGearReserveName(item.name)) return item
            val note = noteFor(item.name)
            val req = item.reqLevel ?: note?.requirements?.level
            val type = item.itemType?.takeIf { it.isNotBlank() }
                ?: ItemType.key(item.name, note?.kind)
            val slot = item.slotHint ?: note?.slot?.takeIf {
                it != com.trueflywood.ligmaraquilum.ligmar.model.Slot.UNKNOWN &&
                    it != com.trueflywood.ligmaraquilum.ligmar.model.Slot.OTHER
            }
            val statsAlready = item.stats.isNotEmpty()
            // Статы рюкзака уже взяты со страницы персонажа. Каталог их не дополняет.
            val filled = if (req == item.reqLevel && type == item.itemType && slot == item.slotHint) {
                item
            } else {
                item.copy(reqLevel = req, itemType = type, slotHint = slot)
            }
            record(
                place = "backpack",
                characterName = characterName,
                itemName = filled.name,
                quality = filled.quality,
                rank = filled.rank,
                appliedPower = filled.power,
                appliedStats = filled.stats,
                statsAlreadyOnItem = statsAlready,
            )
            return filled
        }

        fun fillEquipped(characterName: String, item: EquippedItem): EquippedItem {
            val statsAlready = item.stats.isNotEmpty()
            // Мощь и статы уже взяты из «Надетое». Каталог `Предметы/` их не дополняет.
            val filled = item
            record(
                place = "equipped",
                characterName = characterName,
                itemName = filled.name,
                quality = filled.quality,
                rank = filled.rank,
                appliedPower = filled.power,
                appliedStats = filled.stats,
                statsAlreadyOnItem = statsAlready,
            )
            return filled
        }

        fun fillStash(item: StashItem): StashItem {
            if (isNonGearReserveName(item.name)) return item
            val note = noteFor(item.name)
            val req = item.reqLevel ?: note?.requirements?.level
            val type = item.itemType?.takeIf { it.isNotBlank() }
                ?: ItemType.key(item.name, note?.kind)
            val slot = item.slotHint ?: note?.slot?.takeIf {
                it != com.trueflywood.ligmaraquilum.ligmar.model.Slot.UNKNOWN &&
                    it != com.trueflywood.ligmaraquilum.ligmar.model.Slot.OTHER
            }
            val statsAlready = item.stats.isNotEmpty()
            // Статы тайника уже взяты из заметки, выбранной в Настройках.
            val filled = if (req == item.reqLevel && type == item.itemType && slot == item.slotHint) {
                item
            } else {
                item.copy(reqLevel = req, itemType = type, slotHint = slot)
            }
            record(
                place = "stash",
                characterName = null,
                itemName = filled.name,
                quality = filled.quality,
                rank = filled.rank,
                appliedPower = filled.power,
                appliedStats = filled.stats,
                statsAlreadyOnItem = statsAlready,
            )
            return filled
        }

        return context.copy(
            characters = context.characters.map { card ->
                card.copy(
                    equipped = card.equipped.map { fillEquipped(card.name, it) },
                    backpack = card.backpack.map { fillBackpack(card.name, it) },
                )
            },
            stash = context.stash.copy(items = context.stash.items.map(::fillStash)),
            peerNoteTraces = traces,
        )
    }

    fun loadLibraryBlueprints(): Result<List<BlueprintRef>> {
        val response = api.listNotes(folder = LIBRARY_FOLDER, limit = 200)
        if (!response.ok) {
            // Библиотека может отсутствовать — не валим весь совет.
            return Result(value = emptyList(), error = response.error)
        }
        val paths = api.parseNotePaths(response)
            .filter { it.endsWith(".md", ignoreCase = true) }
        val refs = paths.mapNotNull { path ->
            val markdown = readMarkdown(path) ?: return@mapNotNull BlueprintRef(
                name = path.substringAfterLast('/').removeSuffix(".md"),
                notePath = path,
                closed = false,
            )
            BlueprintNoteParser.parse(markdown, path)
        }
        return Result(value = refs)
    }

    fun loadItemNote(notePath: String): Result<ItemNoteParser.ItemNote> {
        val payload = readNotePayload(notePath) ?: return Result(
            error = "Не удалось прочитать $notePath",
        )
        val name = notePath.substringAfterLast('/').removeSuffix(".md")
        return Result(
            value = ItemNoteParser.parse(
                markdown = payload.content,
                notePath = notePath,
                fallbackName = name,
            ).copy(sourceFrontmatter = payload.frontmatter),
        )
    }

    /**
     * Ищет заметку предмета по имени OCR (`search_notes` + `list_notes` в `Предметы/`).
     * Предпочитает точное совпадение basename под `Ligmar Online/Предметы/`.
     */
    fun findItemNoteByName(name: String): Result<ItemNoteRef> {
        val query = name.trim()
        if (query.isEmpty()) {
            return Result(error = "Пустое имя предмета")
        }
        val wanted = ParsedItemEnricher.normalizeName(query)
            ?: return Result(error = "Пустое имя предмета")

        val candidates = LinkedHashSet<String>()
        val listResponse = api.listNotes(folder = ITEMS_FOLDER, query = query, limit = 100)
        if (listResponse.ok) {
            candidates += api.parseNotePaths(listResponse)
        }
        val searchResponse = api.searchNotes(query)
        if (searchResponse.ok) {
            candidates += api.parseSearchNotePaths(searchResponse)
        }
        if (candidates.isEmpty()) {
            val err = when {
                !listResponse.ok && !searchResponse.ok ->
                    listResponse.error ?: searchResponse.error ?: "search/list notes failed"
                else -> "Заметка предмета не найдена"
            }
            return Result(error = err)
        }

        val scored = candidates
            .asSequence()
            .filter { it.endsWith(".md", ignoreCase = true) }
            .map { path -> scoreItemPath(path, wanted) }
            .filter { it.score > 0 }
            .sortedByDescending { it.score }
            .toList()

        val best = scored.firstOrNull()
            ?: return Result(error = "Заметка предмета не найдена")
        return Result(value = best)
    }

    /**
     * Сопоставляет OCR-[ParsedItem] с заметкой Aquilum и дополняет пробелы из md.
     * При отсутствии имени / заметки / ошибки IPC возвращает исходный item без match.
     */
    fun enrichParsedItem(item: ParsedItem): Enrichment {
        val name = item.name?.trim().orEmpty()
        if (name.isEmpty()) {
            return Enrichment(item = item, matched = false)
        }
        val found = findItemNoteByName(name)
        val ref = found.value
            ?: return Enrichment(
                item = item,
                matched = false,
                error = found.error,
            )
        val noteResult = loadItemNote(ref.notePath)
        val note = noteResult.value
            ?: return Enrichment(
                item = item,
                matched = false,
                notePath = ref.notePath,
                error = noteResult.error,
            )
        if (!ParsedItemEnricher.namesMatch(name, note.name) &&
            !ParsedItemEnricher.namesMatch(name, ref.name)
        ) {
            // list/search мог вернуть слабый hit — не обогащаем чужой карточкой.
            return Enrichment(item = item, matched = false, notePath = ref.notePath)
        }
        return Enrichment(
            item = ParsedItemEnricher.enrich(item, note),
            matched = true,
            notePath = note.notePath,
        )
    }

    private fun scoreItemPath(path: String, wantedFolded: String): ItemNoteRef {
        val basename = path.substringAfterLast('/').removeSuffix(".md")
        val foldedBase = ParsedItemEnricher.normalizeName(basename).orEmpty()
        val underItems = path.contains("/Предметы/", ignoreCase = false) ||
            path.contains("Предметы/", ignoreCase = false)
        var score = 0
        when {
            foldedBase == wantedFolded -> score += 100
            foldedBase.startsWith(wantedFolded) || wantedFolded.startsWith(foldedBase) -> score += 70
            foldedBase.contains(wantedFolded) || wantedFolded.contains(foldedBase) -> score += 40
        }
        if (underItems) score += 25
        if (!underItems && score > 0) score = (score * 0.4).toInt()
        return ItemNoteRef(name = basename, notePath = path, score = score)
    }

    private fun isNonGearReserveName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("чертёж") ||
            lower.contains("чертеж") ||
            lower.contains("фрагмент")
    }

    private fun readMarkdown(notePath: String, heading: String? = null): String? {
        val response = api.readNote(note = notePath, heading = heading)
        if (!response.ok) return null
        return extractContent(response)
    }

    private data class NotePayload(
        val content: String,
        val frontmatter: String? = null,
    )

    private fun readNotePayload(notePath: String): NotePayload? {
        val response = api.readNote(note = notePath)
        if (!response.ok) return null
        val content = extractContent(response) ?: return null
        return NotePayload(content = content, frontmatter = extractFrontmatter(response))
    }

    private fun extractContent(response: AquilumApi.Response): String? {
        when (val result = response.result) {
            is String -> return result
            is JSONObject -> {
                val content = result.optString("content")
                if (content.isNotBlank()) return content
                // batch: notes[]
                result.optJSONArray("notes")?.optJSONObject(0)?.optString("content")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { return it }
            }
        }
        // fallback: весь json result как текст не используем
        return null
    }

    private fun extractFrontmatter(response: AquilumApi.Response): String? {
        val result = response.result as? JSONObject ?: return null
        val direct = result.opt("frontmatter")
        val nested = result.optJSONArray("notes")?.optJSONObject(0)?.opt("frontmatter")
        val value = direct ?: nested ?: return null
        val text = value.toString().trim()
        return text.takeIf { it.isNotEmpty() && it != "null" && it != "{}" }
    }

    companion object {
        const val LIGMAR_FOLDER = AquilumApi.LIGMAR_FOLDER
        const val CHARACTERS_FOLDER = "$LIGMAR_FOLDER/Персонажи"
        const val ITEMS_FOLDER = "$LIGMAR_FOLDER/Предметы"
        const val LIBRARY_FOLDER = "$LIGMAR_FOLDER/Библиотека"
        const val DEFAULT_STASH_NOTE = "$LIGMAR_FOLDER/Тайник.md"

        fun defaultCharacterPath(role: CharacterRole): String =
            "$CHARACTERS_FOLDER/${role.displayName}.md"

        fun stashPathFromSettings(context: android.content.Context): String =
            AdvisorSettings.stashNotePath(context).ifBlank { DEFAULT_STASH_NOTE }
    }
}
