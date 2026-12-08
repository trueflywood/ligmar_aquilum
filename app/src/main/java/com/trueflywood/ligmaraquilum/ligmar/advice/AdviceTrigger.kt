package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem

/**
 * Вход советника.
 * Основной сценарий — [NewItem] после Share/OCR; [ForCharacter] — без нового скрина.
 */
sealed class AdviceTrigger {
    data class NewItem(val item: ParsedItem) : AdviceTrigger()

    /** «Что улучшить» для уже известной карточки. */
    data class ForCharacter(val characterName: String) : AdviceTrigger()
}
