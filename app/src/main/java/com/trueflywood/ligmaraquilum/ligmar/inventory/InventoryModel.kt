package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.model.Slot

enum class Place { EQUIPPED, BACKPACK, STASH }

/** Ссылка на конкретную строку экземпляра. */
data class ItemRef(
    val place: Place,
    /** Путь карточки владельца или заметки тайника. */
    val path: String,
    val name: String,
    val quality: String,
    val params: String,
    /** Номер строки в таблице, если известен. */
    val row: Int? = null,
) {
    val key: String
        get() = listOf(place.name, path, InventoryFormat.fold(name), InventoryFormat.fold(quality), InventoryFormat.fold(params))
            .joinToString("\u0001")

    /** Ключ без места: тот же экземпляр после перемещения. */
    val identity: String
        get() = listOf(InventoryFormat.fold(name), InventoryFormat.fold(quality), InventoryFormat.fold(params)).joinToString("\u0001")
}

enum class MoveKind { EQUIP, UNEQUIP, STASH, TAKE, GIVE, SELL }

/** Команда пользователя над одним экземпляром. [target] — путь карточки получателя. */
data class Move(
    val kind: MoveKind,
    val item: ItemRef,
    val target: String? = null,
    /** После передачи надеть на получателя. */
    val thenEquip: Boolean = false,
    /** Совет про вытесненную вещь: она должна сначала оказаться в рюкзаке. */
    val afterReplacement: Boolean = false,
    /** Номер совета в списке. */
    val number: Int? = null,
    /** Вещь, которая должна заменить вытесненную. */
    val replacement: ItemRef? = null,
)

enum class Placement(val label: String) {
    /** Режим планировщика без явного указания. В окне добавления не предлагается. */
    AUTO("По умолчанию: надеть в пустой слот, иначе в рюкзак"),
    EQUIP("Надеть"),
    BACKPACK("В рюкзак"),
}

/** Одна вещь в списке инвентаря. */
data class InventoryEntry(
    val ref: ItemRef,
    val cells: ItemCells,
    val slot: Slot?,
    val slotLabel: String,
) {
    val movable: Boolean get() = slot != null
}

data class InventoryOwner(
    val path: String,
    val name: String,
    val stash: Boolean,
    val entries: List<InventoryEntry> = emptyList(),
    val used: Int = 0,
    val problem: String? = null,
)

data class InventorySnapshot(val owners: List<InventoryOwner>) {
    val characters: List<InventoryOwner> get() = owners.filter { !it.stash }
    val stash: InventoryOwner? get() = owners.firstOrNull { it.stash }
}

/** Что пересмотреть после мутации. */
data class ReviewScope(
    val slots: Set<Slot>,
    /** Путь карточки → прежние бонусы от снаряжения, если бонус изменился. */
    val bonusBefore: Map<String, Map<String, Int>>,
)
