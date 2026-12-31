package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshot

/**
 * Список инвентаря из уже прочитанного снимка. Каталог `Предметы/` здесь не читается:
 * слот берётся из имени и подсказки. Перемещение перед записью снова читает базу.
 */
object InventorySnapshotFactory {
    fun fromAdvice(snapshot: AdviceSnapshot): InventorySnapshot {
        val cards = snapshot.characterPaths.mapNotNull { path ->
            snapshot.notes[path]?.let { path to it }
        }
        val stash = snapshot.notes[snapshot.stashPath]?.let { snapshot.stashPath to it }
        val planner = InventoryPlanner(cards, stash, EmptyCatalog)
        val snap = planner.snapshot()
        val missing = ArrayList<InventoryOwner>()
        for (path in snapshot.characterPaths) {
            if (path !in snapshot.notes && snap.owners.none { it.path == path }) {
                missing += InventoryOwner(path, InventoryPlanner.baseName(path), false, problem = "Не удалось прочитать $path")
            }
        }
        if (stash == null && snap.owners.none { it.stash }) {
            missing += InventoryOwner(snapshot.stashPath, "Тайник", true, problem = "Не удалось прочитать ${snapshot.stashPath}")
        }
        return InventorySnapshot(
            snap.owners.filter { !it.stash } + missing.filter { !it.stash } +
                snap.owners.filter { it.stash } + missing.filter { it.stash },
        )
    }

    private object EmptyCatalog : Catalog {
        override fun pathOf(name: String): String? = null
        override fun variants(name: String): List<InventoryFormat.Variant> = emptyList()
    }
}
