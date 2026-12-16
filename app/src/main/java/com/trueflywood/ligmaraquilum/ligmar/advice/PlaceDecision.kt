package com.trueflywood.ligmaraquilum.ligmar.advice

/**
 * Аудит одного «места» сравнения: персонаж (надетое + рюкзак) или тайник.
 * Показывается в раскрывающемся блоке под «Совет», чтобы сверить вердикт без paste Aquilum.
 */
data class PlaceDecision(
    /** Заголовок блока: имя персонажа или «Тайник». */
    val title: String,
    val kind: PlaceKind,
    /** Краткая строка в свёрнутом виде (Δ / eligible / доминирует пир). */
    val summary: String,
    /** Полный текст: для персонажа — надетое и рюкзак; для тайника — пиры слота. */
    val detail: String,
)

enum class PlaceKind {
    CHARACTER,
    STASH,
    /** Блок «Почему разобрать» (не место сравнения). */
    DISMANTLE,
}
