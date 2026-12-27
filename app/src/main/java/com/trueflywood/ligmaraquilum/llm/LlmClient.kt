package com.trueflywood.ligmaraquilum.llm

/** Запрос к языковой модели: системные правила и пакет фактов с вопросом. */
data class LlmRequest(
    val system: String,
    val user: String,
)

/** Ошибка обращения к модели. [message] пригоден для показа пользователю и не содержит ключа. */
class LlmException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Клиент языковой модели (фаза 5). Возвращает текст ответа. */
interface LlmClient {
    suspend fun complete(request: LlmRequest): String
}
