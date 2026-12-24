package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.Stash

/**
 * Снимок базы для советника (персонажи + тайник + чертежи Библиотеки).
 * Собирается из [com.trueflywood.ligmaraquilum.ligmar.LigmarRepository] или фикстур в тестах.
 *
 * [profileByClass] — выбор профиля Deathwhisper по каноническому классу («Воин», «Маг», …).
 * Пустая карта = дефолты ([AdviceProfiles.defaultSelection]): авто-оружие для Воина/Убийцы, PvE для Мага/Жреца.
 */
data class AdviceContext(
    val characters: List<CharacterCard> = emptyList(),
    val stash: Stash = Stash(notePath = ""),
    val blueprints: List<BlueprintRef> = emptyList(),
    val profileByClass: Map<String, ProfileSelection> = emptyMap(),
    /** Следы заметок `Предметы/` для вещей мест; пусто в тестах без обогащения. */
    val peerNoteTraces: List<PeerNoteTrace> = emptyList(),
    /**
     * Герой, выбранный на главном экране («Воин», «Маг», …).
     * Предмет для него — «Оставить»; для другого героя — «Отдать».
     * Пусто — прежние вердикты EQUIP/GIVE/KEEP, без переключения по герою.
     */
    val selectedCharacter: String? = null,
)

/**
 * Чертёж из `Ligmar Online/Библиотека/`.
 * [closed] = чертёж уже закрыт / собран; разбор больше не опирается на этот флаг.
 * [recordedAffixes] = подписи аффиксов, уже отмеченные в заметке чертежа.
 */
data class BlueprintRef(
    val name: String,
    val notePath: String,
    val closed: Boolean = false,
    val relatedItemHint: String? = null,
    val recordedAffixes: List<String> = emptyList(),
)
