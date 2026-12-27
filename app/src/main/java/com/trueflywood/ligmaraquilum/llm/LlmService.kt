package com.trueflywood.ligmaraquilum.llm

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import kotlinx.coroutines.CancellationException

sealed class LlmResult {
    /** Включён режим «только правила»: модель не вызывалась. */
    data object RulesOnly : LlmResult()

    data class Answer(
        val text: String,
        /** Вердикт модели, если он разошёлся с движком. Действует вердикт движка. */
        val conflictingVerdict: Verdict? = null,
    ) : LlmResult()

    data class Failure(val message: String) : LlmResult()
}

/**
 * Ответ языковой модели поверх фактов. Вердикты движка не меняет.
 * [client] создаётся только вне режима «только правила».
 */
class LlmService(
    private val rulesOnly: Boolean,
    private val client: () -> LlmClient?,
) {
    suspend fun ask(inputs: List<LlmAdviceInput>, context: AdviceContext, question: String): LlmResult {
        if (rulesOnly) return LlmResult.RulesOnly
        if (question.isBlank()) return LlmResult.Failure("Введите вопрос.")
        if (inputs.isEmpty()) return LlmResult.Failure("Сначала распознайте предмет.")
        val llm = client() ?: return LlmResult.Failure("Укажите ключ API в Настройках.")

        val prompt = LlmPromptBuilder.build(inputs, context, question)
        return try {
            var answer = LlmAnswerGuard.parse(llm.complete(prompt.request))
            var problems = LlmAnswerGuard.violations(answer, prompt)
            if (problems.isNotEmpty()) {
                val retry = prompt.request.copy(
                    user = prompt.request.user +
                        "\n\nПрошлый ответ содержал данные, которых нет в фактах: " +
                        problems.take(8).joinToString(", ") +
                        ". Ответь заново, используя только факты.",
                )
                answer = LlmAnswerGuard.parse(llm.complete(retry))
                problems = LlmAnswerGuard.violations(answer, prompt)
            }
            when {
                answer.text.isBlank() -> LlmResult.Failure("Модель вернула пустой ответ.")
                problems.isNotEmpty() -> LlmResult.Failure(
                    "Ответ модели скрыт: в нём были данные, которых нет в распознанном предмете и базе. " +
                        "Ориентируйтесь на совет выше.",
                )
                else -> LlmResult.Answer(answer.text, LlmAnswerGuard.disagreement(answer, prompt))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LlmException) {
            LlmResult.Failure(e.message ?: "Не удалось получить ответ модели.")
        } catch (_: Exception) {
            LlmResult.Failure("Не удалось получить ответ модели.")
        }
    }
}
