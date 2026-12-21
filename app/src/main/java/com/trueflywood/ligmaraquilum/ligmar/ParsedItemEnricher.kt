package com.trueflywood.ligmaraquilum.ligmar

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.vision.OcrTextNormalizer

/**
 * Дополняет [ParsedItem] полями из заметки Aquilum.
 * OCR остаётся источником правды для уже заполненных полей; md закрывает пробелы.
 */
object ParsedItemEnricher {
    fun enrich(item: ParsedItem, note: ItemNoteParser.ItemNote): ParsedItem {
        val quality = item.quality.takeIf { it != ItemQuality.UNKNOWN } ?: note.quality
        val tier = item.rank.takeIf { it != ItemRank.UNKNOWN }
            ?: item.tier.takeIf { it != ItemRank.UNKNOWN }
            ?: note.tier
        val variant = ItemNoteParser.pickVariant(note, quality, tier)

        val mergedQuality = quality.takeIf { it != ItemQuality.UNKNOWN }
            ?: variant?.quality?.takeIf { it != ItemQuality.UNKNOWN }
            ?: ItemQuality.UNKNOWN
        val mergedTier = tier.takeIf { it != ItemRank.UNKNOWN }
            ?: variant?.tier?.takeIf { it != ItemRank.UNKNOWN }
            ?: ItemRank.UNKNOWN

        val slotLabel = item.slotLabel?.takeIf { it.isNotBlank() } ?: note.slotLabel
        val slot = when {
            item.slot != Slot.UNKNOWN && item.slot != Slot.OTHER -> item.slot
            note.slot != Slot.UNKNOWN -> note.slot
            slotLabel != null -> Slot.parse(slotLabel)
            else -> item.slot
        }

        val name = chooseName(item.name, note.name)
        val power = item.power ?: ItemNoteParser.powerForPeer(note, mergedQuality, mergedTier)
        val stats = if (item.stats.isNotEmpty()) {
            item.stats
        } else {
            note.stats.ifEmpty {
                ItemNoteParser.statsForPeer(note, mergedQuality, mergedTier)
            }
        }
        // Ячейки — свойство конкретного ролла на карточке. Без строк OCR → NONE,
        // не подтягиваем шаблон из md (иначе ложные «7 пустых / 7»).
        val sockets = item.gemSockets
        val requirements = mergeRequirements(item.requirements, note.requirements)
        val kind = item.kind?.takeIf { it.isNotBlank() } ?: note.kind

        val confidenceBoost = when {
            name != null && note.notePath.isNotBlank() -> 0.08f
            else -> 0f
        }

        return item.copy(
            name = name,
            power = power,
            slotLabel = slotLabel,
            slot = slot,
            tier = mergedTier,
            quality = mergedQuality,
            stats = stats,
            gemSockets = sockets,
            requirements = requirements,
            kind = kind,
            aquilumNotePath = note.notePath,
            confidence = (item.confidence + confidenceBoost).coerceIn(0f, 1f),
        )
    }

    fun namesMatch(ocrName: String?, noteName: String): Boolean {
        val left = normalizeName(ocrName) ?: return false
        val right = normalizeName(noteName) ?: return false
        if (left == right) return true
        if (left.length >= 4 && (right.contains(left) || left.contains(right))) return true
        return false
    }

    fun normalizeName(raw: String?): String? {
        val folded = OcrTextNormalizer.foldForMatch(raw.orEmpty())
            .replace(Regex("""\s+"""), " ")
            .trim()
        return folded.takeIf { it.isNotEmpty() }
    }

    private fun chooseName(ocrName: String?, noteName: String): String? {
        val ocr = ocrName?.trim()?.takeIf { it.isNotBlank() }
        val note = noteName.trim().takeIf { it.isNotBlank() }
        return when {
            ocr == null -> note
            note == null -> ocr
            namesMatch(ocr, note) -> note // каноническое имя из базы
            else -> ocr
        }
    }

    private fun mergeRequirements(
        primary: ParsedRequirements,
        fallback: ParsedRequirements,
    ): ParsedRequirements = ParsedRequirements(
        world = primary.world ?: fallback.world,
        level = primary.level ?: fallback.level,
        strength = primary.strength ?: fallback.strength,
        agility = primary.agility ?: fallback.agility,
        intellect = primary.intellect ?: fallback.intellect,
        classes = primary.classes.ifEmpty { fallback.classes },
        healthPowder = primary.healthPowder ?: fallback.healthPowder,
        manaPowder = primary.manaPowder ?: fallback.manaPowder,
    )
}
