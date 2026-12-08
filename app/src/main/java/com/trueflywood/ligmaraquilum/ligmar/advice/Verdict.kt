package com.trueflywood.ligmaraquilum.ligmar.advice

/** Вердикт детерминированного советника (фаза 3). */
enum class Verdict(val displayName: String) {
    EQUIP("Надеть"),
    KEEP("Оставить"),
    GIVE("Отдать"),
    SWAP("Обменять"),
    STASH("В тайник"),
    DISASSEMBLE("Разобрать"),
    SELL("Продать"),
}
