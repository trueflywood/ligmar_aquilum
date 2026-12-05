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
    val descriptionExcerpt: String? = null,
)
