package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.persist.AdviceSnapshotStore
import java.io.File

/**
 * Снимок базы в памяти процесса и на диске.
 * [restore] только читает диск. [currentOrLoad] читает базу, лишь если снимка ещё нет.
 * [reload] всегда читает базу и заменяет снимок.
 */
object AdviceSnapshots {
    private val lock = Any()
    private var cached: AdviceSnapshot? = null
    private var diskRead = false
    private var rootSeen: String? = null

    fun restore(root: File): AdviceSnapshot? = synchronized(lock) {
        ensureDisk(root)
        cached
    }

    fun currentOrLoad(
        root: File,
        characterPaths: List<String>,
        stashPath: String,
        load: () -> AdviceSnapshot,
    ): AdviceSnapshot {
        val existing = restore(root)
        if (existing != null && pathsMatch(existing, characterPaths, stashPath)) return existing
        return reload(root, load)
    }

    fun reload(root: File, load: () -> AdviceSnapshot): AdviceSnapshot {
        val loaded = load()
        synchronized(lock) {
            cached = loaded
            diskRead = true
            rootSeen = root.absolutePath
            AdviceSnapshotStore.save(root, loaded)
        }
        return loaded
    }

    /** Заменяет одну карточку уже сохранённого снимка. Без снимка ничего не создаёт. */
    fun replaceCard(root: File, path: String, markdown: String): AdviceSnapshot? = synchronized(lock) {
        ensureDisk(root)
        val current = cached ?: return null
        val name = path.substringAfterLast('/').removeSuffix(".md")
        val card = CharacterCardParser.parse(markdown, path, name)
        val characters = current.context.characters.toMutableList()
        val index = characters.indexOfFirst { it.notePath == path || it.name == card.name }
        if (index >= 0) characters[index] = card else characters += card
        val notes = current.notes.toMutableMap()
        notes[path] = markdown
        val updated = current.copy(
            context = current.context.copy(characters = characters),
            notes = notes,
        )
        cached = updated
        AdviceSnapshotStore.save(root, updated)
        updated
    }

    fun replace(root: File, snapshot: AdviceSnapshot) = synchronized(lock) {
        cached = snapshot
        diskRead = true
        rootSeen = root.absolutePath
        AdviceSnapshotStore.save(root, snapshot)
    }

    fun resetForTests() = synchronized(lock) {
        cached = null
        diskRead = false
        rootSeen = null
    }

    private fun ensureDisk(root: File) {
        val key = root.absolutePath
        if (diskRead && rootSeen == key) return
        cached = AdviceSnapshotStore.load(root)
        diskRead = true
        rootSeen = key
    }

    private fun pathsMatch(snapshot: AdviceSnapshot, characterPaths: List<String>, stashPath: String): Boolean =
        snapshot.matches(characterPaths, stashPath)
}

/** Контекст для расчёта: снимок плюс текущие профили и выбранный герой. */
fun AdviceSnapshot.contextForAdvice(
    profileByClass: Map<String, ProfileSelection>,
    selectedCharacter: String?,
): AdviceContext = context.copy(
    profileByClass = profileByClass,
    selectedCharacter = selectedCharacter,
)

fun AdviceSnapshot.card(path: String): CharacterCard? =
    context.characters.firstOrNull { it.notePath == path }
