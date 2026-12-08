package com.trueflywood.ligmaraquilum.ligmar.advice

/**
 * Один совет по предмету / персонажу.
 * UI минимум: заголовок, почему, кому/куда.
 */
data class Advice(
    val verdict: Verdict,
    val title: String,
    val why: String,
    val whomOrWhere: String? = null,
    val itemName: String? = null,
    /** Чем выше, тем раньше в списке (внутренний приоритет). */
    val priority: Int = 0,
) {
    fun displayTitle(): String = when {
        verdict == Verdict.GIVE && !whomOrWhere.isNullOrBlank() ->
            "${verdict.displayName} $whomOrWhere"
        else -> title.ifBlank { verdict.displayName }
    }
}
