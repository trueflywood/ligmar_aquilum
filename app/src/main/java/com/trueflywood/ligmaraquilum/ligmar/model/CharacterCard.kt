package com.trueflywood.ligmaraquilum.ligmar.model

data class CharacterCard(
    val name: String,
    val notePath: String,
    val role: String? = null,
    val level: Int? = null,
    val recommendedBuild: String? = null,
    val stats: Stats = Stats(),
    val equipped: List<EquippedItem> = emptyList(),
    val backpack: List<BackpackItem> = emptyList(),
    /** Вместимость рюкзака (слотов), если указана в карточке: «Рюкзак (12/20)». */
    val backpackCapacity: Int? = null,
    /** Занято слотов; по умолчанию — число строк рюкзака (стак = 1 слот). */
    val backpackUsed: Int? = null,
    val descriptionExcerpt: String? = null,
) {
    /** `true`/`false` если известна вместимость; `null` если данных нет. */
    fun isBackpackFull(): Boolean? {
        val capacity = backpackCapacity?.takeIf { it > 0 } ?: return null
        val used = (backpackUsed ?: backpack.size).coerceAtLeast(0)
        return used >= capacity
    }
}
