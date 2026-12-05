package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem

/**
 * Имя файла иконки по конвенции фикстур:
 * `{имя}-{редкость}-{tier}[-plusN].png` (кириллица, kebab-case).
 *
 * Пример: `волшебный-капюшон-редкий-ii-plus2.png`
 */
object IconFilename {

    fun from(item: ParsedItem): String? {
        val slug = slugify(item.name) ?: return null
        val quality = qualitySlug(item.quality) ?: return null
        val tier = tierSlug(item.tier) ?: return null
        val plus = item.enchant?.takeIf { it > 0 }?.let { "-plus$it" }.orEmpty()
        return "$slug-$quality-$tier$plus.png"
    }

    fun slugify(name: String?): String? {
        val raw = name?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val folded = buildString(raw.length) {
            for (ch in raw.lowercase()) {
                when (ch) {
                    'ё' -> append('е')
                    in 'а'..'я', in 'a'..'z', in '0'..'9' -> append(ch)
                    '-', '_', ' ', '\t' -> append('-')
                    else -> Unit
                }
            }
        }
        val collapsed = folded
            .replace(Regex("-{2,}"), "-")
            .trim('-')
        return collapsed.takeIf { it.isNotEmpty() }
    }

    fun qualitySlug(quality: ItemQuality): String? = when (quality) {
        ItemQuality.COMMON -> "обыкновенный"
        ItemQuality.UNCOMMON -> "необычный"
        ItemQuality.RARE -> "редкий"
        ItemQuality.EPIC -> "эпический"
        ItemQuality.LEGENDARY -> "легендарный"
        ItemQuality.SPECIAL -> "особый"
        ItemQuality.UNKNOWN -> null
    }

    fun tierSlug(tier: ItemRank): String? =
        tier.takeIf { it != ItemRank.UNKNOWN }?.label?.lowercase()
}
