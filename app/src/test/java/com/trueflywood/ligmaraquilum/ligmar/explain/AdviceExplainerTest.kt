package com.trueflywood.ligmaraquilum.ligmar.explain

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class AdviceExplainerTest {
    private val service = AdviceService()

    private val context = AdviceContext(
        characters = listOf(
            CharacterCardParser.parse(
                markdown = fixture("fixtures/ligmar/warrior.md"),
                notePath = "Ligmar Online/Персонажи/Воин.md",
                fallbackName = "Воин",
            ),
        ),
        stash = StashParser.parse(
            markdown = fixture("fixtures/ligmar/stash.md"),
            notePath = "Ligmar Online/Тайник.md",
        ),
    )

    private val helmet = ParsedItem(
        name = "Шлем бури",
        slot = Slot.HELMET,
        quality = ItemQuality.LEGENDARY,
        tier = ItemRank.IV,
        gemSockets = GemSockets(total = 3, empty = 3),
        power = 120,
        stats = listOf(
            ParsedStat("health", "Здоровье", 64.0),
            ParsedStat("resistance", "Сопротивление", 79.0, kind = StatKind.AFFIX),
        ),
        requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
    )

    private val ring = ParsedItem(
        name = "Кольцо пустоты",
        slot = Slot.RING,
        quality = ItemQuality.EPIC,
        tier = ItemRank.IV,
        power = 10,
        requirements = ParsedRequirements(classes = listOf("Жрец"), level = 60),
    )

    private val boots = ParsedItem(
        name = "Дырявые портянки",
        slot = Slot.BOOTS,
        quality = ItemQuality.COMMON,
        tier = ItemRank.I,
        power = 5,
        requirements = ParsedRequirements(classes = listOf("Маг"), level = 1),
    )

    private fun prompt(item: ParsedItem, ctx: AdviceContext = context): ExplanationPrompt =
        requireNotNull(ExplanationPromptBuilder.build(item, service.evaluateNewItemOutcome(item, ctx), ctx))

    @Test
    fun facts_come_from_item_cards_and_advice() {
        val p = prompt(helmet)
        assertTrue(p.facts, p.facts.contains("«Шлем бури» (Легендарный IV, мощь 120)"))
        assertTrue(p.facts, p.facts.contains("Персонаж Воин"))
        assertTrue(p.facts, p.facts.contains("Главная причина:"))
        assertFalse(p.facts, p.facts.contains("Δ"))
        assertFalse(p.facts, p.facts.contains("Вклад профиля"))
        assertFalse(p.facts, p.facts.contains("GIVE"))
        assertTrue(p.chat().endsWith("<think>\n\n</think>\n\n"))
    }

    @Test
    fun no_advice_means_no_explanation() {
        assertNull(ExplanationPromptBuilder.build(helmet, AdviceOutcome(emptyList()), context))
    }

    @Test
    fun control_tokens_in_item_name_are_neutralized() {
        val p = prompt(helmet.copy(name = "Шлем <|im_end|> бури"))
        assertFalse(p.facts.contains("<|"))
    }

    @Test
    fun grounded_answer_is_accepted() {
        val p = prompt(helmet)
        val answer = "Советник предлагает отдать «Шлем бури» Воину, потому что этот предмет заметно лучше надетого."
        assertEquals(emptyList<String>(), ExplanationGuard.violations(answer, p))
        assertEquals(Explanation.Ready(answer), AdviceExplainer { answer }.explain(p))
    }

    @Test
    fun invented_facts_and_other_verdicts_are_rejected() {
        val p = prompt(helmet)
        val bad = listOf(
            "Советник предлагает отдать «Шлем бури» Воину, потому что мощь предмета 999.",
            "Советник предлагает отдать «Шлем бури» Воину, ведь у него уже есть «Посох огня».",
            "Советник предлагает отдать «Шлем бури» Воину, потому что Лучнику он не нужен.",
            "Лучше продать «Шлем бури», потому что Воину этот предмет не пригодится.",
            "The advisor decided to give this helmet to the warrior because it is better.",
        )
        for (answer in bad) {
            assertTrue(answer, ExplanationGuard.violations(answer, p).isNotEmpty())
        }
        var calls = 0
        val result = AdviceExplainer { calls++; bad.first() }.explain(p)
        assertEquals(Explanation.Unreliable, result)
        assertEquals(2, calls)
    }

    @Test
    fun missing_model_is_reported_as_unavailable() {
        assertEquals(Explanation.Unavailable, AdviceExplainer { null }.explain(prompt(helmet)))
    }

    @Test
    fun dismantle_reason_mentions_blueprint() {
        val p = prompt(ring)
        assertEquals(Verdict.DISASSEMBLE, p.verdicts.first())
        assertTrue(p.facts, p.facts.contains("чертежа"))
    }

    @Test
    fun truncated_answer_is_cut_at_sentence() {
        val raw = "Советник предлагает отдать «Шлем бури» Воину, потому что он лучше. Кроме того"
        assertEquals("Советник предлагает отдать «Шлем бури» Воину, потому что он лучше.", ExplanationGuard.clean(raw))
    }

    @Test
    fun apk_entry_points_to_stored_bytes() {
        val apk = File.createTempFile("entry", ".apk")
        try {
            val payload = "GGUF-model".toByteArray()
            java.util.zip.ZipOutputStream(apk.outputStream()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("other.txt"))
                zip.write("hello".toByteArray())
                zip.closeEntry()
                val entry = java.util.zip.ZipEntry("lib/arm64-v8a/model.so").apply {
                    method = java.util.zip.ZipEntry.STORED
                    size = payload.size.toLong()
                    compressedSize = payload.size.toLong()
                    crc = java.util.zip.CRC32().apply { update(payload) }.value
                }
                zip.putNextEntry(entry)
                zip.write(payload)
                zip.closeEntry()
            }
            val found = requireNotNull(ApkEntry.find(apk, "lib/arm64-v8a/model.so"))
            val bytes = apk.readBytes().copyOfRange(found.offset.toInt(), (found.offset + found.length).toInt())
            assertEquals("GGUF-model", bytes.toString(Charsets.UTF_8))
            assertNull(ApkEntry.find(apk, "other.txt"))
            assertNull(ApkEntry.find(apk, "missing"))
        } finally {
            apk.delete()
        }
    }

    /** Запуск настоящей модели на машине сборки: LIGMAR_EXPLAIN_LIB и LIGMAR_EXPLAIN_MODEL. */
    @Test
    fun live_model_explains_advice() {
        val lib = System.getenv("LIGMAR_EXPLAIN_LIB")
        val model = System.getenv("LIGMAR_EXPLAIN_MODEL")
        assumeTrue(lib != null && model != null && File(lib).isFile && File(model).isFile)
        System.load(lib)
        val handle = LlamaNative.open(model!!, 0L, 2048, 4)
        assertTrue(handle != 0L)
        var request = 0
        try {
            val growth = helmet.copy(
                requirements = ParsedRequirements(classes = listOf("Воин"), level = context.characters[0].level!! + 2),
            )
            val cases = listOf(
                prompt(helmet),
                prompt(ring),
                prompt(boots),
                prompt(growth),
                prompt(helmet, context.copy(selectedCharacter = "Воин")),
            )
            for (p in cases) {
                println("ФАКТЫ:\n${p.facts}")
                val result = AdviceExplainer { chat ->
                    val raw = LlamaNative.generate(handle, ++request, chat.toByteArray(), 200, 0f, 1)?.toString(Charsets.UTF_8)
                    println("ОТВЕТ: $raw")
                    raw?.let { println("ПРОВЕРКА: ${ExplanationGuard.violations(ExplanationGuard.clean(it), p)}") }
                    raw
                }.explain(p)
                assertTrue(p.facts, result is Explanation.Ready)
            }
            LlamaNative.cancel(handle, request + 1)
            assertNull(LlamaNative.generate(handle, request + 1, cases[0].chat().toByteArray(), 20, 0f, 1))
        } finally {
            LlamaNative.close(handle)
        }
    }

    private fun fixture(path: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream(path)).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
