package com.trueflywood.ligmaraquilum.ligmar.advice

/**
 * Вердикты плюс аудит по местам (персонажи + тайник).
 * [placeDecisions] обычно: по одному блоку на каждого персонажа контекста и один «Тайник».
 */
data class AdviceOutcome(
    val advice: List<Advice>,
    val placeDecisions: List<PlaceDecision> = emptyList(),
)
