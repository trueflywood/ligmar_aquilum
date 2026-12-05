package com.trueflywood.ligmaraquilum.ligmar.model

data class BackpackItem(
    val name: String,
    val quality: ItemQuality = ItemQuality.UNKNOWN,
    val rank: ItemRank = ItemRank.UNKNOWN,
    val quantity: Int = 1,
    val sockets: GemSockets = GemSockets.NONE,
    val slotHint: Slot? = null,
    val raw: Map<String, String> = emptyMap(),
)
