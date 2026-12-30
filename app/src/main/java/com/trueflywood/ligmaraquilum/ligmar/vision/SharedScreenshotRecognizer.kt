package com.trueflywood.ligmaraquilum.ligmar.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.trueflywood.ligmaraquilum.SharedImageStore
import com.trueflywood.ligmaraquilum.ligmar.advice.FlaskAdvisor
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import java.io.File
import kotlin.math.abs

/**
 * Запуск Phase 2b на списке Share-скринов: группировка → crop + OCR → карточки для UI.
 */
class SharedScreenshotRecognizer(
    private val textRecognizer: TextRecognizer,
) {
    data class Card(
        val sourceIds: List<String>,
        val multiFrame: Boolean,
        val item: ParsedItem,
        val iconBitmap: Bitmap?,
        val summary: String,
        /** Распознанное со скрина, без полей, подставленных из базы. */
        val recognized: ParsedItem = item,
    )

    suspend fun recognize(items: List<SharedImageStore.Item>): List<Card> {
        if (items.isEmpty()) return emptyList()
        val parser = ScreenshotItemParser(textRecognizer = textRecognizer)
        val cropper = IconCropper()
        val contents = HashMap<String, ScreenshotGrouper.FrameContent>()
        val groups = ScreenshotGrouper.resolve(items) { shared ->
            contents[shared.id] ?: parser.inspect(loadArgb(shared.file)).also { contents[shared.id] = it }
        }
        val cards = ArrayList<Card>(groups.size)
        for (group in groups) {
            val frames = group.frames.mapIndexed { index, shared ->
                val image = loadArgb(shared.file)
                val role = when {
                    !group.multiFrame -> ScreenshotItemParser.Frame.Role.FULL
                    index == 0 -> ScreenshotItemParser.Frame.Role.TOP
                    else -> ScreenshotItemParser.Frame.Role.BOTTOM
                }
                ScreenshotItemParser.Frame(image, role)
            }
            val parsed = parser.parse(frames)
            val iconSource = frames.first().image
            val iconBitmap = parsed.iconBounds?.let { bounds ->
                iconSource.crop(bounds).toBitmap()
            } ?: cropper.find(iconSource)?.let { found ->
                iconSource.crop(found.bounds).toBitmap()
            }
            cards += Card(
                sourceIds = group.frames.map { it.id },
                multiFrame = group.multiFrame,
                item = parsed,
                iconBitmap = iconBitmap,
                summary = formatSummary(parsed),
            )
        }
        return cards
    }

    fun close() {
        when (textRecognizer) {
            is AutoCloseable -> textRecognizer.close()
            is MlKitTextRecognizer -> textRecognizer.close()
            is TessRussianTextRecognizer -> textRecognizer.close()
        }
    }

    companion object {
        /** Мало разобранных полей: совет по такой карточке может быть неточным. */
        fun isWeakRecognition(item: ParsedItem): Boolean {
            if (item.name.isNullOrBlank()) return true
            val hasQuality = item.quality != ItemQuality.UNKNOWN
            val hasTier = item.tier != ItemRank.UNKNOWN
            if (FlaskAdvisor.isFlask(item)) {
                return !(hasQuality || hasTier || item.effect != null)
            }
            val hasSlot = (item.slot != Slot.UNKNOWN && item.slot != Slot.OTHER) ||
                !item.slotLabel.isNullOrBlank()
            val hasStats = item.stats.isNotEmpty() || item.power != null
            val filled = listOf(hasQuality, hasTier, hasSlot, hasStats).count { it }
            return filled < 3
        }

        fun formatSummary(item: ParsedItem): String = buildString {
            val title = item.name?.ifBlank { null } ?: "(без названия)"
            appendLine(title)
            val meta = listOfNotNull(
                item.quality.takeIf { it != ItemQuality.UNKNOWN }?.displayName,
                item.tier.takeIf { it != ItemRank.UNKNOWN }?.label,
                item.enchant?.let { "+$it" },
            )
            if (meta.isNotEmpty()) appendLine(meta.joinToString(" · "))
            val slotShown = item.slotLabel?.takeIf { it.isNotBlank() }
                ?: item.slot.takeIf { it != Slot.UNKNOWN && it != Slot.OTHER }?.displayName
            val powerSlot = listOfNotNull(
                item.power?.let { "Мощь $it" },
                slotShown,
            )
            if (powerSlot.isNotEmpty()) appendLine(powerSlot.joinToString(" · "))
            if (item.stats.isNotEmpty()) {
                // Оружие: сначала физ./маг. атака и скорость, затем остальные аффиксы.
                val ordered = item.stats.sortedBy { stat ->
                    when (stat.key) {
                        "physicalAttack", "magicAttack" -> 0
                        "attackSpeed" -> 1
                        else -> 2
                    }
                }
                appendLine(
                    ordered.take(8).joinToString("\n") { stat ->
                        formatStatLine(stat)
                    },
                )
            }
            val reqBits = listOfNotNull(
                item.requirements.world?.takeIf { it != ItemRank.UNKNOWN }?.let { "Мир ${it.label}" },
                item.requirements.level?.let { "Ур. $it" },
                item.requirements.strength?.let { "Сила $it" },
                item.requirements.agility?.let { "Ловк. $it" },
                item.requirements.intellect?.let { "Инт. $it" },
                item.requirements.classes.takeIf { it.isNotEmpty() }
                    ?.let { "Класс ${it.joinToString("/")}" },
            )
            if (reqBits.isNotEmpty()) appendLine("Требования: ${reqBits.joinToString(" · ")}")
            item.effect?.let { effect ->
                appendLine(
                    effect.text
                        ?: "Эффект: ${effect.restores} ${effect.amount}/${effect.durationSec}с",
                )
            }
            if (item.gemSockets.total > 0) {
                appendLine("Ячейки: ${item.gemSockets.empty} пустых / ${item.gemSockets.total}")
            }
        }.trimEnd()

        /**
         * База: `Защита: 81`; аффикс: `Сопротивление: +32 (22–80)`;
         * заточка: `Защита: 18 +6` (bonus / kind=ENCHANT).
         */
        internal fun formatStatLine(stat: ParsedStat): String {
            when {
                stat.min != null && stat.max != null ->
                    return "${stat.label}: ${fmt(stat.min)}–${fmt(stat.max)}"
                stat.key == "attackSpeed" ->
                    return "${fmt(stat.value)}${stat.unit ?: " удар/с"}"
            }
            val range = if (stat.rangeMin != null && stat.rangeMax != null) {
                " (${fmt(stat.rangeMin)}–${fmt(stat.rangeMax)})"
            } else {
                ""
            }
            val bonus = stat.bonus?.let { " +${fmt(it)}" }.orEmpty()
            val valueText = when (stat.kind) {
                StatKind.AFFIX -> signedAffixValue(stat.value) + stat.unit.orEmpty()
                else -> fmt(stat.value) + stat.unit.orEmpty()
            }
            return "${stat.label}: $valueText$bonus$range"
        }

        private fun signedAffixValue(value: Double?): String {
            if (value == null) return "?"
            return when {
                value > 0 -> "+${fmt(value)}"
                value < 0 -> "-${fmt(abs(value))}"
                else -> fmt(value)
            }
        }

        private fun fmt(value: Double?): String {
            if (value == null) return "?"
            return if (value % 1.0 == 0.0) value.toInt().toString()
            else "%.2f".format(value).trimEnd('0').trimEnd('.')
        }

        fun loadArgb(file: File): ArgbImage {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts)
                ?: error("Не удалось декодировать ${file.name}")
            return argbImageFromBitmap(bitmap)
        }

        fun createDefault(context: Context): SharedScreenshotRecognizer {
            val tess = TessRussianTextRecognizer(context.applicationContext)
            return SharedScreenshotRecognizer(
                textRecognizer = NormalizingTextRecognizer(tess),
            )
        }
    }
}
