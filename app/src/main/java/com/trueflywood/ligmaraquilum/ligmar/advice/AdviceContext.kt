package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.Stash

/**
 * Снимок базы для советника (персонажи + тайник + чертежи Библиотеки).
 * Собирается из [com.trueflywood.ligmaraquilum.ligmar.LigmarRepository] или фикстур в тестах.
 */
data class AdviceContext(
    val characters: List<CharacterCard> = emptyList(),
    val stash: Stash = Stash(notePath = ""),
    val blueprints: List<BlueprintRef> = emptyList(),
)

/**
 * Чертёж из `Ligmar Online/Библиотека/`.
 * [closed] = чертёж уже закрыт / собран (не нужен разбор IV).
 * [recordedAffixes] = подписи аффиксов, уже отмеченные в заметке чертежа.
 */
data class BlueprintRef(
    val name: String,
    val notePath: String,
    val closed: Boolean = false,
    val relatedItemHint: String? = null,
    val recordedAffixes: List<String> = emptyList(),
)
