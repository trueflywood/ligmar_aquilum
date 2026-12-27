package com.trueflywood.ligmaraquilum.ligmar.explain

import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict

/** Проверяет, что объяснение модели держится фактов и не спорит с вердиктом. */
object ExplanationGuard {
    private val NUMBER = Regex("""\d+(?:[.,]\d+)?""")
    private val ROMAN = Regex("""(?<![\p{L}])(VIII|VII|VI|IV|V|III|II|I)(?![\p{L}])""")
    private val QUOTED = Regex("""«([^«»]{1,80})»|"([^"]{1,80})"|“([^”]{1,80})”""")

    private val FAMILIES: Map<String, List<String>> = mapOf(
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
        "ремень" to listOf("ремень", "ремн"),
        "кастеты" to listOf("кастет"),
        "кинжал" to listOf("кинжал"),
        "стилет" to listOf("стилет"),
        "посох" to listOf("посох"),
        "арбалет" to listOf("арбалет"),
        "топор" to listOf("топор"),
        "кольцо" to listOf("кольц", "колец"),
        "плащ" to listOf("плащ"),
        "пояс" to emptyList(),
        "молот" to emptyList(),
        "меч" to emptyList(),
        "лук" to emptyList(),
        "щит" to emptyList(),
    )

    private val EXACT_FORMS = mapOf(
        "лук" to setOf("лук", "лука", "луку", "луком", "луке", "луки", "луков"),
        "щит" to setOf("щит", "щита", "щиту", "щитом", "щите", "щиты", "щитов"),
        "меч" to setOf("меч", "меча", "мечу", "мечом", "мече", "мечи", "мечей"),
        "пояс" to setOf("пояс", "пояса", "поясу", "поясом", "поясе", "поясы", "поясов"),
        "молот" to setOf("молот", "молота", "молоту", "молотом", "молоте", "молоты", "молотов"),
    )

    private val CLASSES = mapOf(
        "маг" to setOf("маг", "мага", "магу", "магом", "маге", "маги", "магов"),
        "воин" to setOf("воин", "воина", "воину", "воином", "воине", "воины", "воинов"),
        "убийца" to setOf("убийца", "убийцы", "убийце", "убийцу", "убийцей", "убийц"),
        "лучник" to setOf("лучник", "лучника", "лучнику", "лучником", "лучнике", "лучники", "лучников"),
        "жрец" to setOf("жрец", "жреца", "жрецу", "жрецом", "жреце", "жрецы", "жрецов"),
        "страж" to setOf("страж", "стража", "стражу", "стражем", "страже", "стражи", "стражей"),
    )

    fun clean(raw: String): String {
        var text = raw.replace(Regex("""(?s)<think>.*?</think>"""), "")
            .replace("**", "")
            .replace(Regex("""(?m)^\s*(?:[-*•]|\d{1,2}[.)])\s+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        text = text.removePrefix("Объяснение:").trim()
        if (text.isNotEmpty() && text.last() !in ".!?»\")") {
            val cut = text.indexOfLast { it == '.' || it == '!' || it == '?' }
            text = if (cut > 40) text.substring(0, cut + 1) else text
        }
        return text
    }

    /** Нарушения; пустой список — объяснение можно показать. */
    fun violations(text: String, prompt: ExplanationPrompt): List<String> {
        if (text.length < 30) return listOf("слишком короткий ответ")
        val out = ArrayList<String>()
        val letters = text.filter { it.isLetter() }
        val cyrillic = letters.count { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }
        if (letters.isEmpty() || cyrillic * 10 < letters.length * 8) out += "ответ не на русском"
        if (text.contains("<|") || text.contains("</think>")) out += "служебные метки"
        if (Regex("""пример [аб](?![\p{L}])""").containsMatchIn(normalize(text))) out += "образец из запроса"

        val facts = normalize(prompt.facts)
        val factWords = words(prompt.facts).toSet()
        val known = prompt.knownItems.map(::normalize)

        for (match in QUOTED.findAll(text)) {
            val quoted = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.trim().orEmpty()
            val normalized = normalize(quoted)
            if (normalized.isEmpty() || facts.contains(normalized) || known.any { it == normalized }) continue
            val parts = words(quoted).filter { it.length > 2 }
            if (parts.any { !hasStem(it, factWords) }) out += "название «$quoted»"
        }

        for (family in families(text) - families(prompt.facts)) out += "тип предмета «$family»"

        val factClasses = classes(prompt.facts + " " + prompt.knownCharacters.joinToString(" "))
        for (klass in classes(text) - factClasses) out += "персонаж «$klass»"

        for (number in numbers(text) - numbers(prompt.facts)) out += "число $number"
        val factRoman = ROMAN.findAll(prompt.facts).map { it.value }.toSet()
        for (roman in ROMAN.findAll(text).map { it.value }.toSet() - factRoman) out += "ранг $roman"

        for (suggested in suggestedVerdicts(text)) {
            if (prompt.verdicts.none { sameDirection(it, suggested) }) {
                out += "другой вердикт «${suggested.displayName}»"
            }
        }
        return out.distinct()
    }

    private fun sameDirection(a: Verdict, b: Verdict): Boolean {
        val keep = setOf(Verdict.EQUIP, Verdict.KEEP, Verdict.GIVE, Verdict.SWAP)
        return a == b || (a in keep && b in keep)
    }

    private fun suggestedVerdicts(text: String): List<Verdict> {
        val lower = normalize(text)
        val actions = listOf(
            Verdict.EQUIP to "(надеть|надевать|надень|наденьте)",
            Verdict.SELL to "(продать|продавать|продай|продайте)",
            Verdict.DISASSEMBLE to "(разобрать|разбирать|разбери|разберите)",
            Verdict.KEEP to "(оставить|оставь|оставьте)",
            Verdict.GIVE to "(отдать|отдай|отдайте)",
        )
        val lead = "(лучше|стоит|советую|рекомендую|советует|рекомендует|предлагает|решил)" +
            "\\s+(?:(?:его|ее|этот предмет|предмет|все же|просто)\\s+)?"
        val out = ArrayList<Verdict>()
        for ((verdict, action) in actions) {
            for (match in Regex("(?<![\\p{L}])$lead$action(?![\\p{L}])").findAll(lower)) {
                val before = lower.substring((match.range.first - 4).coerceAtLeast(0), match.range.first)
                if (before.trimEnd().endsWith("не")) continue
                out += verdict
            }
        }
        return out.distinct()
    }

    private fun numbers(text: String): Set<String> = NUMBER.findAll(text).map { match ->
        val value = match.value.replace(',', '.')
        if ('.' in value) value.trimEnd('0').trimEnd('.') else value
    }.toSet()

    private fun families(text: String): Set<String> {
        val ws = words(text)
        return FAMILIES.filter { (family, stems) ->
            val exact = EXACT_FORMS[family]
            ws.any { w -> if (exact != null) w in exact else stems.any { w.startsWith(it) } }
        }.keys
    }

    private fun classes(text: String): Set<String> {
        val ws = words(text).toSet()
        return CLASSES.filterValues { forms -> forms.any { it in ws } }.keys
    }

    private fun hasStem(word: String, factWords: Set<String>): Boolean {
        if (word in factWords) return true
        val stem = word.take((word.length - 3).coerceAtLeast(3))
        return factWords.any { it.startsWith(stem) }
    }

    private fun normalize(text: String): String = text.lowercase().replace('ё', 'е')

    private fun words(text: String): List<String> =
        Regex("""[\p{L}\d]+""").findAll(normalize(text)).map { it.value }.toList()
}
