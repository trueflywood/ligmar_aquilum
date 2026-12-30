package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import kotlin.math.roundToInt

/**
 * Фаза C: лестница quality/rank плюс взвешенные дельты характеристик.
 *
 * Вклад стата = вес профиля × величина × коэффициент kind (BASE/AFFIX/ENCHANT).
 * Если у кандидата или пира нет строк статов — обе стороны остаются на лестнице
 * [ItemScore] (quality/rank/◆/заточка/мощь).
 */
internal object StatBlend {
    /**
     * Делитель взвешенной суммы: типичный valued-ролл двигает оценку на единицы–десятки,
     * шаг качества (100) по-прежнему грубее одного аффикса.
     */
    const val BLEND_DIVISOR = 12.0

    /**
     * Снижение требований («-16% Требования») и времени активации («-7% Время активации»)
     * пишется с минусом, но усиливает вещь: в оценку идёт модуль.
     */
    private val REDUCTION_KEYS = setOf("requirementsReduction", "castTimeReduction")

    data class Scores(
        val candidate: Int,
        val peer: Int,
        val blended: Boolean,
        val candidatePoints: Int = 0,
        val peerPoints: Int = 0,
    ) {
        val delta: Int get() = candidate - peer
    }

    fun scores(
        candidateLadder: Int,
        candidateStats: List<ParsedStat>,
        peerLadder: Int,
        peerStats: List<ParsedStat>,
        profile: AdviceProfile,
    ): Scores {
        if (candidateStats.isEmpty() || peerStats.isEmpty()) {
            return Scores(candidate = candidateLadder, peer = peerLadder, blended = false)
        }
        val candidatePoints = points(candidateStats, profile)
        val peerPoints = points(peerStats, profile)
        return Scores(
            candidate = candidateLadder + candidatePoints,
            peer = peerLadder + peerPoints,
            blended = true,
            candidatePoints = candidatePoints,
            peerPoints = peerPoints,
        )
    }

    fun points(stats: List<ParsedStat>, profile: AdviceProfile): Int {
        var sum = 0.0
        for (stat in stats) {
            val key = AdviceProfiles.resolveStatKey(stat)
            val weight = profile.statWeight(key)
            if (weight <= 0) continue
            val value = if (key in REDUCTION_KEYS) kotlin.math.abs(magnitude(stat)) else magnitude(stat)
            sum += weight * value * AdviceProfiles.kindFactor(stat.kind)
        }
        return (sum / BLEND_DIVISOR).roundToInt()
    }

    fun magnitude(stat: ParsedStat): Double {
        stat.value?.let { return it }
        val min = stat.min
        val max = stat.max
        if (min != null && max != null) return (min + max) / 2.0
        max?.let { return it }
        min?.let { return it }
        return 0.0
    }

    /**
     * Человекочитаемые дельты для «почему» / аудита мест.
     * Пустая строка, если сравнивать нечего.
     */
    fun formatCompare(
        candidateStats: List<ParsedStat>,
        peerStats: List<ParsedStat>,
        profile: AdviceProfile,
        peerLabel: String,
        limit: Int = 6,
    ): String {
        if (candidateStats.isEmpty()) return ""
        if (peerStats.isEmpty()) {
            return "Статы «$peerLabel» в заметке Aquilum не найдены — сравнение по качеству и рангу."
        }
        val scores = scores(0, candidateStats, 0, peerStats, profile)
        val lines = deltaLines(candidateStats, peerStats, profile).take(limit)
        return buildString {
            append("Характеристики vs «$peerLabel»")
            if (lines.isNotEmpty()) {
                append(": ")
                append(lines.joinToString("; "))
            }
            val weighted = scores.candidatePoints - scores.peerPoints
            append(". Вклад профиля ")
            if (weighted > 0) append("+")
            append(weighted)
            append(".")
        }
    }

    private data class Keyed(
        val key: String,
        val label: String,
        val kind: StatKind,
        val value: Double,
    )

    private fun index(stats: List<ParsedStat>): Map<String, Keyed> {
        val out = LinkedHashMap<String, Keyed>()
        for (stat in stats) {
            val key = AdviceProfiles.resolveStatKey(stat)
            val id = "$key|${stat.kind}"
            val prev = out[id]
            val value = magnitude(stat)
            if (prev == null) {
                out[id] = Keyed(key, stat.label.ifBlank { key }, stat.kind, value)
            } else {
                out[id] = prev.copy(value = prev.value + value)
            }
        }
        return out
    }

    private fun deltaLines(
        candidateStats: List<ParsedStat>,
        peerStats: List<ParsedStat>,
        profile: AdviceProfile,
    ): List<String> {
        val left = index(candidateStats)
        val right = index(peerStats)
        val ids = LinkedHashSet<String>().apply {
            addAll(left.keys)
            addAll(right.keys)
        }
        return ids.mapNotNull { id ->
            val a = left[id]
            val b = right[id]
            val key = a?.key ?: b?.key ?: return@mapNotNull null
            val label = a?.label ?: b?.label ?: key
            val kind = a?.kind ?: b?.kind ?: StatKind.BASE
            val av = a?.value ?: 0.0
            val bv = b?.value ?: 0.0
            val diff = av - bv
            if (diff == 0.0) return@mapNotNull null
            val weight = profile.statWeight(key)
            Triple(weight, kotlin.math.abs(diff), formatDelta(label, kind, bv, av, diff))
        }.sortedWith(
            compareByDescending<Triple<Int, Double, String>> { it.first }
                .thenByDescending { it.second },
        ).map { it.third }
    }

    private fun formatDelta(
        label: String,
        kind: StatKind,
        peer: Double,
        candidate: Double,
        diff: Double,
    ): String {
        val kindLabel = when (kind) {
            StatKind.BASE -> "база"
            StatKind.AFFIX -> "аффикс"
            StatKind.ENCHANT -> "заточка"
        }
        val sign = if (diff > 0) "+" else ""
        return "$label ${fmt(peer)} → ${fmt(candidate)} ($sign${fmt(diff)}, $kindLabel)"
    }

    private fun fmt(value: Double): String {
        val asInt = value.toInt().toDouble()
        return if (value == asInt) value.toInt().toString() else {
            String.format(java.util.Locale.US, "%.1f", value)
        }
    }
}
