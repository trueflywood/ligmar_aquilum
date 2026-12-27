package com.trueflywood.ligmaraquilum.llm

import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import org.json.JSONException
import org.json.JSONObject

/** Разобранный ответ модели. */
data class LlmAnswer(
    val text: String,
    val items: List<String> = emptyList(),
    val verdict: Verdict? = null,
)

/** Проверяет, что ответ модели держится фактов, и ищет расхождение с вердиктом движка. */
object LlmAnswerGuard {
    private val NUMBER = Regex("""\d+(?:[.,]\d+)?""")
    private val ROMAN = Regex("""(?<![\p{L}])(VIII|VII|VI|IV|V|III|II|I)(?![\p{L}])""")
    private val QUOTED = Regex("""«([^«»]{1,80})»|"([^"]{1,80})"""")
    private val LIST_MARKER = Regex("""(?m)^\s*\d{1,2}[.)]\s""")

    private val FAMILIES: List<Pair<String, List<String>>> = listOf(
        "капюшон" to listOf("капюшон"),
        "наголовье" to listOf("наголов"),
        "шлем" to listOf("шлем"),
        "подвеска" to listOf("подвеск"),
        "амулет" to listOf("амулет"),
        "кулон" to listOf("кулон"),
        "ожерелье" to listOf("ожерел"),
        "мантия" to listOf("манти"),
        "кираса" to listOf("кирас"),
        "доспех" to listOf("доспех"),
        "поножи" to listOf("понож"),
        "брюки" to listOf("брюк"),
        "штаны" to listOf("штан"),
        "башмаки" to listOf("башмак"),
        "сапоги" to listOf("сапог"),
        "рукавицы" to listOf("рукавиц"),
        "наручи" to listOf("наруч"),
        "перчатки" to listOf("перчат"),
        "сумка" to listOf("сумк"),
        "пояс" to listOf("пояс"),
        "ремень" to listOf("ремень", "ремн"),
        "кастеты" to listOf("кастет"),
        "кинжал" to listOf("кинжал"),
        "стилет" to listOf("стилет"),
        "посох" to listOf("посох"),
        "арбалет" to listOf("арбалет"),
        "топор" to listOf("топор"),
        "молот" to listOf("молот"),
        "меч" to listOf("меч"),
        "кольцо" to listOf("кольц", "колец"),
        "плащ" to listOf("плащ"),
        "лук" to listOf("лук"),
        "щит" to listOf("щит"),
    )

    private val EXACT_FORMS = mapOf(
        "лук" to setOf("лук", "лука", "луку", "луком", "луке", "луки", "луков"),
        "щит" to setOf("щит", "щита", "щиту", "щитом", "щите", "щиты", "щитов"),
        "меч" to setOf("меч", "меча", "мечу", "мечом", "мече", "мечи", "мечей"),
        "пояс" to setOf("пояс", "пояса", "поясу", "поясом", "поясе", "поясы", "поясов"),
        "молот" to setOf("молот", "молота", "молоту", "молотом", "молоте", "молоты", "молотов"),
    )

    fun parse(raw: String): LlmAnswer {
        val cleaned = raw.replace(Regex("""(?s)<think>.*?</think>"""), "").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val json = JSONObject(cleaned.substring(start, end + 1))
                val answer = json.optString("answer").trim()
                if (answer.isNotEmpty()) {
                    val array = json.optJSONArray("items")
                    val items = if (array == null) emptyList() else (0 until array.length())
                        .map { array.optString(it).trim().trim('«', '»', '"') }
                        .filter { it.isNotEmpty() }
                    return LlmAnswer(answer, items, verdictOf(json.optString("verdict")))
                }
            } catch (_: JSONException) {
                // Ниже — обычный текст.
            }
        }
        if (cleaned.contains("\"answer\"")) return LlmAnswer("")
        return LlmAnswer(cleaned)
    }

    /** Нарушения фактов; пустой список — ответ можно показать. */
    fun violations(answer: LlmAnswer, prompt: LlmPrompt): List<String> {
        val out = ArrayList<String>()
        val facts = LlmText.normalize(prompt.facts)
        val factWords = LlmText.words(prompt.facts).toSet()
        val known = prompt.knownItems.map { LlmText.normalize(it) }

        for (item in answer.items) {
            val name = LlmText.normalize(item)
            if (known.none { it == name } && !facts.contains(name)) {
                out += "предмет «$item»"
            }
        }

        val body = answer.text.replace(LIST_MARKER, "")
        for (match in QUOTED.findAll(body)) {
            val quoted = match.groupValues[1].ifEmpty { match.groupValues[2] }.trim()
            val normalized = LlmText.normalize(quoted)
            if (normalized.isEmpty() || facts.contains(normalized)) continue
            val words = LlmText.words(quoted).filter { it.length > 2 }
            val looksLikeItem = families(quoted).isNotEmpty()
            if (looksLikeItem && words.any { !hasStem(it, factWords) }) {
                out += "предмет «$quoted»"
            }
        }

        val factFamilies = families(prompt.facts)
        for (family in families(body) - factFamilies) {
            out += "тип предмета «$family»"
        }

        val factNumbers = numbers(prompt.facts)
        for (number in numbers(body) - factNumbers) {
            out += "число $number"
        }
        val factRoman = ROMAN.findAll(prompt.facts).map { it.value }.toSet()
        for (roman in ROMAN.findAll(body).map { it.value }.toSet() - factRoman) {
            out += "уровень $roman"
        }
        return out.distinct()
    }

    /** Вердикт модели, если он расходится с вердиктом движка. */
    fun disagreement(answer: LlmAnswer, prompt: LlmPrompt): Verdict? {
        val engine = prompt.verdicts.map { it.verdict }.toSet()
        if (engine.isEmpty()) return null
        val declared = answer.verdict
        if (declared != null && engine.none { sameDirection(it, declared) }) return declared
        return suggestedInText(answer.text).firstOrNull { suggested ->
            engine.none { sameDirection(it, suggested) }
        }
    }

    private fun sameDirection(a: Verdict, b: Verdict): Boolean {
        val keep = setOf(Verdict.EQUIP, Verdict.KEEP, Verdict.GIVE, Verdict.SWAP)
        return a == b || (a in keep && b in keep)
    }

    private fun suggestedInText(text: String): List<Verdict> {
        val lower = LlmText.normalize(text)
        val actions = listOf(
            Verdict.EQUIP to "(надеть|надевать|надень|наденьте)",
            Verdict.SELL to "(продать|продавать|продай|продайте)",
            Verdict.DISASSEMBLE to "(разобрать|разбирать|разбери|разберите)",
            Verdict.KEEP to "(оставить|оставь|оставьте)",
        )
        val out = ArrayList<Verdict>()
        for ((verdict, action) in actions) {
            val lead = "(лучше|стоит|советую|рекомендую|следует|нужно|надо|предлагаю)\\s+(?:(?:его|ее|этот предмет|предмет|все же|все-таки|просто)\\s+)?"
            val pattern = Regex("(?<![\\p{L}])$lead$action(?![\\p{L}])")
            for (match in pattern.findAll(lower)) {
                val before = lower.substring((match.range.first - 4).coerceAtLeast(0), match.range.first)
                if (before.trimEnd().endsWith("не")) continue
                out += verdict
            }
            val direct = Regex("(?<![\\p{L}])$action(?![\\p{L}])")
            for (match in direct.findAll(lower)) {
                if (match.value.endsWith("ть")) continue
                val before = lower.substring((match.range.first - 4).coerceAtLeast(0), match.range.first)
                if (before.trimEnd().endsWith("не")) continue
                out += verdict
            }
        }
        return out.distinct()
    }

    private fun verdictOf(raw: String): Verdict? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        return Verdict.entries.firstOrNull {
            value.equals(it.name, ignoreCase = true) ||
                value.startsWith(it.name + " ", ignoreCase = true) ||
                value.equals(it.displayName, ignoreCase = true)
        }
    }

    private fun numbers(text: String): Set<String> = NUMBER.findAll(text).map { match ->
        val value = match.value.replace(',', '.')
        if ('.' in value) value.trimEnd('0').trimEnd('.') else value
    }.toSet()

    private fun families(text: String): Set<String> {
        val words = LlmText.words(text)
        return FAMILIES.filter { (family, stems) ->
            val exact = EXACT_FORMS[family]
            words.any { word ->
                if (exact != null) word in exact else stems.any { word.startsWith(it) }
            }
        }.map { it.first }.toSet()
    }

    private fun hasStem(word: String, factWords: Set<String>): Boolean {
        if (word in factWords) return true
        val stem = word.take((word.length - 3).coerceAtLeast(3))
        return factWords.any { it.startsWith(stem) }
    }
}
