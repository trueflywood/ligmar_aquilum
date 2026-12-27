package com.trueflywood.ligmaraquilum.ligmar.explain

/** Локальная языковая модель. null — генерация не удалась или отменена. */
fun interface LocalTextModel {
    fun complete(prompt: String): String?
}

sealed class Explanation {
    data class Ready(val text: String) : Explanation()
    data object Unreliable : Explanation()
    data object Unavailable : Explanation()
}

/** Получает объяснение от модели и пропускает только ответы, согласованные с фактами. */
class AdviceExplainer(private val model: LocalTextModel) {
    fun explain(prompt: ExplanationPrompt): Explanation {
        for (strict in listOf(false, true)) {
            val raw = model.complete(prompt.chat(strict)) ?: return Explanation.Unavailable
            val text = ExplanationGuard.clean(raw)
            if (ExplanationGuard.violations(text, prompt).isEmpty()) return Explanation.Ready(text)
        }
        return Explanation.Unreliable
    }
}
