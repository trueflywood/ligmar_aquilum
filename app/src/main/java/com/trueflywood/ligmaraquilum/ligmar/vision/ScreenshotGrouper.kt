package com.trueflywood.ligmaraquilum.ligmar.vision

import android.graphics.BitmapFactory
import com.trueflywood.ligmaraquilum.SharedImageStore
import java.io.File

/**
 * Группирует накопленные Share-скрины в одиночные кадры или пары top+bottom.
 *
 * Эвристика: два подряд по времени (в пределах [maxGapMs]) с близкой шириной →
 * первый = TOP, второй = BOTTOM (порядок шаринга tooltip со скроллом).
 * [group] даёт только кандидатов; [resolve] проверяет их по содержимому кадров.
 */
object ScreenshotGrouper {
    data class Group(
        val frames: List<SharedImageStore.Item>,
        val multiFrame: Boolean,
    )

    fun group(
        items: List<SharedImageStore.Item>,
        maxGapMs: Long = 120_000L,
        widthToleranceRatio: Float = 0.08f,
        shortContinuationMaxHeightRatio: Float = 0.55f,
    ): List<Group> {
        if (items.isEmpty()) return emptyList()
        val chronological = items.sortedBy { it.addedAtMs }
        val out = ArrayList<Group>()
        var i = 0
        while (i < chronological.size) {
            val first = chronological[i]
            val second = chronological.getOrNull(i + 1)
            if (second != null &&
                second.addedAtMs - first.addedAtMs in 0..maxGapMs &&
                looksLikeScrollContinuation(
                    first.file,
                    second.file,
                    widthToleranceRatio,
                    shortContinuationMaxHeightRatio,
                )
            ) {
                out += Group(frames = listOf(first, second), multiFrame = true)
                i += 2
            } else {
                out += Group(frames = listOf(first), multiFrame = false)
                i += 1
            }
        }
        // Показывать новые сверху: разворачиваем группы
        return out.asReversed()
    }

    /** Что видно на кадре при проверке пары. */
    data class FrameContent(val hasHeader: Boolean, val hasIcon: Boolean = false)

    /**
     * Как [group], но пара склеивается, только если шапка карточки есть максимум на одном кадре.
     * Две шапки — два разных предмета, добавленных подряд. Шапка только на втором кадре —
     * кадры пришли в обратном порядке.
     */
    suspend fun resolve(
        items: List<SharedImageStore.Item>,
        maxGapMs: Long = 120_000L,
        content: suspend (SharedImageStore.Item) -> FrameContent,
    ): List<Group> {
        val chronological = items.sortedBy { it.addedAtMs }
        val out = ArrayList<Group>()
        var i = 0
        while (i < chronological.size) {
            val first = chronological[i]
            val second = chronological.getOrNull(i + 1)
            var pair: List<SharedImageStore.Item>? = null
            if (second != null &&
                second.addedAtMs - first.addedAtMs in 0..maxGapMs &&
                looksLikeScrollContinuation(first.file, second.file, 0.08f, 0.55f)
            ) {
                val a = content(first)
                val b = content(second)
                pair = when {
                    a.hasHeader && b.hasHeader -> null
                    !a.hasHeader && b.hasHeader && !a.hasIcon -> listOf(second, first)
                    else -> listOf(first, second)
                }
            }
            if (pair != null) {
                out += Group(frames = pair, multiFrame = true)
                i += 2
            } else {
                out += Group(frames = listOf(first), multiFrame = false)
                i += 1
            }
        }
        return out.asReversed()
    }

    /**
     * Пара top+bottom: либо почти та же ширина (два полных кадра),
     * либо второй кадр заметно ниже (типичный crop нижней части tooltip).
     */
    private fun looksLikeScrollContinuation(
        top: File,
        bottom: File,
        widthTolerance: Float,
        shortHeightRatio: Float,
    ): Boolean {
        val a = decodeSize(top) ?: return false
        val b = decodeSize(bottom) ?: return false
        val widthDiff = kotlin.math.abs(a.first - b.first).toFloat()
        val widthBase = maxOf(a.first, b.first).toFloat().coerceAtLeast(1f)
        if (widthDiff / widthBase <= widthTolerance) return true
        return b.second.toFloat() <= a.second * shortHeightRatio
    }

    private fun decodeSize(file: File): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        return opts.outWidth to opts.outHeight
    }
}
