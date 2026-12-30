package com.trueflywood.ligmaraquilum

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Ход и итог «Добавить в инвентарь» и советы после перемещения для одной карточки.
 * Блок стоит в [parent] ниже совета и скрыт, пока показывать нечего.
 * [cardStatus] — строка «Сохранить в базу» на самой карточке; видна только одна из двух строк.
 */
internal class InventoryResultBlock(parent: ViewGroup, private val cardStatus: TextView) {
    val view: View = LayoutInflater.from(parent.context).inflate(R.layout.item_inventory_result, parent, false)
    private val status: TextView = view.findViewById(R.id.inventoryStatus)
    val review: LinearLayout = view.findViewById(R.id.inventoryReview)

    init {
        parent.addView(view)
    }

    /** Пустой текст скрывает строку. */
    fun showStatus(text: String) {
        cardStatus.visibility = View.GONE
        status.text = text
        status.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        refresh()
    }

    fun hideStatus() {
        status.visibility = View.GONE
        refresh()
    }

    fun showReview(visible: Boolean) {
        review.visibility = if (visible) View.VISIBLE else View.GONE
        refresh()
    }

    private fun refresh() {
        val shown = status.visibility == View.VISIBLE || review.visibility == View.VISIBLE
        view.visibility = if (shown) View.VISIBLE else View.GONE
    }
}
