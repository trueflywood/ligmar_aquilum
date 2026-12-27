package com.trueflywood.ligmaraquilum.llm

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmServiceTest {
    private fun fixture(path: String) = javaClass.classLoader!!.getResource(path)!!.readText()

    private val warrior = CharacterCardParser.parse(
        markdown = fixture("fixtures/ligmar/warrior.md"),
        notePath = "Ligmar Online/Персонажи/Воин.md",
        fallbackName = "Воин",
    )
    private val mage = CharacterCard(name = "Маг", notePath = "m", role = "Маг", level = 30)
    private val context = AdviceContext(
        characters = listOf(mage, warrior),
        stash = StashParser.parse(fixture("fixtures/ligmar/stash.md"), "Ligmar Online/Тайник.md"),
        selectedCharacter = "Воин",
    )
    private val helmet = ParsedItem(
        name = "Ржавый шлем",
        slot = Slot.HELMET,
        quality = ItemQuality.COMMON,
        tier = ItemRank.I,
        power = 12,
        stats = listOf(ParsedStat(key = "defense", label = "Защита", value = 9.0)),
        requirements = ParsedRequirements(level = 10, strength = 120),
        rawOcrText = "сырой-ocr-мусор",
        aquilumNotePath = "Ligmar Online/Предметы/секретный-путь.md",
    )
    private val outcome = AdviceService().evaluateNewItemOutcome(helmet, context)
    private val inputs = listOf(LlmAdviceInput(helmet, outcome))
    private val question = "почему воину не этот шлем?"

    private class FakeClient(vararg replies: String) : LlmClient {
        private val queue = ArrayDeque(replies.toList())
        val requests = ArrayList<LlmRequest>()
        override suspend fun complete(request: LlmRequest): String {
            requests += request
            return queue.removeFirst()
        }
    }

    private fun reply(answer: String, items: List<String> = emptyList(), verdict: String = "SELL") =
        JSONObject().put("answer", answer).put("items", JSONArray(items)).put("verdict", verdict).toString()

    @Test
    fun prompt_contains_item_verdict_card_and_question() {
        val prompt = LlmPromptBuilder.build(inputs, context, question)
        val facts = prompt.facts
        assertTrue(facts.contains("«Ржавый шлем»"))
        assertTrue(facts.contains("Защита: 9"))
        assertTrue(facts.contains("SELL (Продать)"))
        assertTrue(facts.contains("«Шлем берсерка»"))
        assertTrue(facts.contains("Сила 105"))
        assertTrue(facts.contains("Не хватает Силы: 15"))
        assertTrue(facts.contains("Воин (о нём вопрос): требования не выполнены"))
        assertTrue(prompt.request.user.contains("ГЛАВНОЕ ДЛЯ ОТВЕТА:\n- Воин (о нём вопрос)"))
        assertTrue(facts.indexOf("--- Воин ---") < facts.indexOf("--- Маг ---"))
        assertTrue(prompt.request.user.endsWith(question))
        assertFalse(facts.contains("сырой-ocr-мусор"))
        assertFalse(facts.contains("секретный-путь"))
        assertTrue("Шлем берсерка" in prompt.knownItems)
    }

    @Test
    fun grounded_answer_is_shown() = runTest {
        val text = "Воину не хватает Силы: нужно 120, а у него 105. " +
            "К тому же на нём уже «Шлем берсерка» Эпический III, поэтому «Ржавый шлем» лучше продать."
        val client = FakeClient(reply(text, listOf("Шлем берсерка", "Ржавый шлем")))
        val result = LlmService(false) { client }.ask(inputs, context, question)
        assertEquals(LlmResult.Answer(text), result)
        assertEquals(1, client.requests.size)
    }

    @Test
    fun invented_facts_are_rejected_after_retry() = runTest {
        val bad = reply("У воина есть «Шлем дракона» с защитой 999.", listOf("Шлем дракона"))
        val client = FakeClient(bad, bad)
        val result = LlmService(false) { client }.ask(inputs, context, question)
        assertTrue(result is LlmResult.Failure)
        assertEquals(2, client.requests.size)
        assertTrue(client.requests[1].user.contains("Шлем дракона"))
    }

    @Test
    fun inflected_item_name_is_accepted() {
        val prompt = LlmPromptBuilder.build(inputs, context, question)
        val answer = LlmAnswer("Для «Ржавого шлема» не хватает Силы.")
        assertEquals(emptyList<String>(), LlmAnswerGuard.violations(answer, prompt))
    }

    @Test
    fun retry_can_fix_answer() = runTest {
        val client = FakeClient("Возьмите посох.", "У воина Сила 105.")
        val result = LlmService(false) { client }.ask(inputs, context, question)
        assertEquals(LlmResult.Answer("У воина Сила 105."), result)
    }

    @Test
    fun conflicting_verdict_is_flagged_and_engine_verdict_stays() = runTest {
        val client = FakeClient(reply("Этот шлем лучше надеть.", verdict = "EQUIP"))
        val result = LlmService(false) { client }.ask(inputs, context, question) as LlmResult.Answer
        assertEquals(Verdict.EQUIP, result.conflictingVerdict)
        assertEquals(Verdict.SELL, outcome.advice.first().verdict)
    }

    @Test
    fun negated_recommendation_is_not_conflict() {
        val prompt = LlmPromptBuilder.build(inputs, context, question)
        val answer = LlmAnswer("Его не стоит надевать и не надевайте.")
        assertNull(LlmAnswerGuard.disagreement(answer, prompt))
    }

    @Test
    fun rules_only_never_creates_client() = runTest {
        val service = LlmService(true) { error("client must not be created") }
        assertEquals(LlmResult.RulesOnly, service.ask(inputs, context, question))
    }

    @Test
    fun missing_key_is_reported() = runTest {
        val result = LlmService(false) { null }.ask(inputs, context, question)
        assertTrue((result as LlmResult.Failure).message.contains("ключ"))
    }

    @Test
    fun fenced_json_is_parsed() {
        val parsed = LlmAnswerGuard.parse("```json\n" + reply("Ответ", listOf("«Ржавый шлем»")) + "\n```")
        assertEquals(LlmAnswer("Ответ", listOf("Ржавый шлем"), Verdict.SELL), parsed)
    }

    @Test
    fun client_sends_chat_completion() = runTest {
        var seenUrl = ""
        var seenHeaders = emptyMap<String, String>()
        var seenBody = ""
        val client = OpenAiCompatibleLlmClient("https://example.com/v1/", "m1", "test-key") { url, headers, body ->
            seenUrl = url
            seenHeaders = headers
            seenBody = body
            LlmHttpResponse(200, """{"choices":[{"message":{"content":"привет"}}]}""")
        }
        assertEquals("привет", client.complete(LlmRequest("sys", "usr")))
        assertEquals("https://example.com/v1/chat/completions", seenUrl)
        assertEquals("Bearer test-key", seenHeaders["Authorization"])
        val json = JSONObject(seenBody)
        assertEquals("m1", json.getString("model"))
        assertEquals("usr", json.getJSONArray("messages").getJSONObject(1).getString("content"))
    }

    @Test
    fun client_errors_do_not_leak_key() = runTest {
        val unauthorized = OpenAiCompatibleLlmClient("https://example.com/v1", "m", "test-key") { _, _, _ ->
            LlmHttpResponse(401, "bad test-key")
        }
        val offline = OpenAiCompatibleLlmClient("https://example.com/v1", "m", "test-key") { _, _, _ ->
            throw IOException("test-key")
        }
        for (client in listOf(unauthorized, offline)) {
            val result = LlmService(false) { client }.ask(inputs, context, question) as LlmResult.Failure
            assertFalse(result.message.contains("test-key"))
        }
        assertNull(OpenAiCompatibleLlmClient.endpoint("http://example.com/v1"))
    }
}
