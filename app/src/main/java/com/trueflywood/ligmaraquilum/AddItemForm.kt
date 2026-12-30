package com.trueflywood.ligmaraquilum

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import com.trueflywood.ligmaraquilum.ligmar.inventory.AddItemChoice
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryFormat

/** Содержимое окна добавления предмета: группы «Получатель» и «Куда». */
internal class AddItemForm(context: Context, val choice: AddItemChoice) {
    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val d = context.resources.displayMetrics.density
        setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
    }

    val recipients = RadioGroup(context)
    val placeTitle = title(context, "Куда")
    val places = RadioGroup(context)

    init {
        view.addView(title(context, "Получатель"))
        choice.owners.forEachIndexed { i, o ->
            val label = if (o.stash) "Тайник" else "${o.name} (${o.used}/${InventoryFormat.CAPACITY})"
            recipients.addView(RadioButton(context).apply { id = RECIPIENT + i; text = label })
        }
        recipients.check(RECIPIENT + choice.index)
        view.addView(recipients)
        view.addView(placeTitle)
        AddItemChoice.PLACEMENTS.forEachIndexed { i, p ->
            places.addView(RadioButton(context).apply { id = PLACE + i; text = p.label })
        }
        view.addView(places)
        sync()
        recipients.setOnCheckedChangeListener { _, id ->
            choice.selectRecipient(id - RECIPIENT)
            sync()
        }
        places.setOnCheckedChangeListener { _, id ->
            AddItemChoice.PLACEMENTS.getOrNull(id - PLACE)?.let(choice::selectPlacement)
        }
    }

    private fun sync() {
        places.check(PLACE + AddItemChoice.PLACEMENTS.indexOf(choice.placement))
        placeTitle.visibility = if (choice.showsPlacement) View.VISIBLE else View.GONE
        places.visibility = placeTitle.visibility
    }

    private fun title(context: Context, value: String) = TextView(context).apply {
        text = value
        setTypeface(typeface, Typeface.BOLD)
    }

    private companion object {
        const val RECIPIENT = 1000
        const val PLACE = 2000
    }
}
