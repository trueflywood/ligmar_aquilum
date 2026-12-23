package com.trueflywood.ligmaraquilum.ligmar.model

/** Характеристики персонажа (база / от снаряжения / итог). */
data class StatLine(
    val name: String,
    val base: Int? = null,
    val fromGear: Int? = null,
    val total: Int? = null,
)

data class Stats(
    val lines: List<StatLine> = emptyList(),
) {
    fun byName(name: String): StatLine? =
        lines.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun totalOrBase(name: String): Int? {
        val line = byName(name) ?: return null
        line.total?.let { return it }
        val base = line.base
        val gear = line.fromGear
        return when {
            base != null && gear != null -> base + gear
            base != null -> base
            else -> gear
        }
    }
}
