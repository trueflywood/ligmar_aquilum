package com.trueflywood.ligmaraquilum.ligmar.advice

/**
 * Вердикты плюс аудит по местам (персонажи + тайник).
 * [placeDecisions] обычно: по одному блоку на каждого персонажа контекста и один «Тайник».
 * [dismantleWhy] — блок «Почему разобрать», если основной вердикт DISASSEMBLE.
 */
data class AdviceOutcome(
    val advice: List<Advice>,
    val placeDecisions: List<PlaceDecision> = emptyList(),
    val dismantleWhy: PlaceDecision? = null,
    /** Подсказка сравнить с пиром того же типа/уровня; вердикт не меняет. */
    val comparisonHint: String? = null,
    /** Имя вещи, с которой просят сравнить, если подсказка показана. */
    val comparisonHintPeerName: String? = null,
    /** Где лежит эта вещь: «надето у …» / «в рюкзаке …» / «в тайнике». */
    val comparisonHintPeerLocation: String? = null,
)
