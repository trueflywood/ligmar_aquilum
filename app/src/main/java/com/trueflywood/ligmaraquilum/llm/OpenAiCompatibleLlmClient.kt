package com.trueflywood.ligmaraquilum.llm

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** HTTP-транспорт, чтобы клиент можно было проверить без сети. */
fun interface LlmHttpTransport {
    fun post(url: String, headers: Map<String, String>, body: String): LlmHttpResponse
}

data class LlmHttpResponse(val code: Int, val body: String)

/** Клиент OpenAI-совместимого `POST {baseUrl}/chat/completions`. */
class OpenAiCompatibleLlmClient(
    private val baseUrl: String,
    private val model: String,
    private val apiKey: String,
    private val transport: LlmHttpTransport = UrlConnectionTransport,
) : LlmClient {

    override suspend fun complete(request: LlmRequest): String = withContext(Dispatchers.IO) {
        val endpoint = endpoint(baseUrl) ?: throw LlmException("Адрес API должен начинаться с https://")
        if (apiKey.isBlank()) throw LlmException("Не указан ключ API")
        if (model.isBlank()) throw LlmException("Не указана модель")

        val payload = JSONObject()
            .put("model", model.trim())
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", request.system))
                    .put(JSONObject().put("role", "user").put("content", request.user)),
            )
        val headers = mapOf(
            "Authorization" to "Bearer ${apiKey.trim()}",
            "Content-Type" to "application/json; charset=utf-8",
            "Accept" to "application/json",
        )
        val response = try {
            transport.post(endpoint, headers, payload.toString())
        } catch (e: SocketTimeoutException) {
            throw LlmException("Модель не ответила вовремя. Попробуйте ещё раз.", e)
        } catch (e: IOException) {
            throw LlmException("Нет связи с сервисом модели. Проверьте интернет.", e)
        }
        when (response.code) {
            in 200..299 -> parse(response.body)
            401, 403 -> throw LlmException("Сервис модели отклонил ключ API. Проверьте ключ в Настройках.")
            404 -> throw LlmException("Сервис модели не нашёл адрес или модель. Проверьте их в Настройках.")
            429 -> throw LlmException("Сервис модели ограничил запросы или закончился лимит. Попробуйте позже.")
            else -> throw LlmException("Сервис модели вернул ошибку ${response.code}.")
        }
    }

    private fun parse(body: String): String {
        val content = try {
            val message = JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            when (val raw = message.opt("content")) {
                is String -> raw
                is JSONArray -> (0 until raw.length()).joinToString("") { i ->
                    raw.optJSONObject(i)?.optString("text").orEmpty()
                }
                else -> ""
            }
        } catch (e: JSONException) {
            throw LlmException("Сервис модели вернул непонятный ответ.", e)
        }
        if (content.isBlank()) throw LlmException("Модель вернула пустой ответ.")
        return content.trim()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_MODEL = "gpt-6-luna"

        /** Полный адрес chat/completions или null, если адрес не HTTPS. */
        fun endpoint(baseUrl: String): String? {
            val trimmed = baseUrl.trim().trimEnd('/')
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) return null
            if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
            return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
        }
    }
}

private object UrlConnectionTransport : LlmHttpTransport {
    private const val MAX_RESPONSE_CHARS = 512 * 1024

    override fun post(url: String, headers: Map<String, String>, body: String): LlmHttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val out = StringBuilder()
                val buffer = CharArray(8192)
                while (out.length < MAX_RESPONSE_CHARS) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    out.append(buffer, 0, read)
                }
                out.toString()
            }.orEmpty()
            return LlmHttpResponse(code, text)
        } finally {
            connection.disconnect()
        }
    }
}
