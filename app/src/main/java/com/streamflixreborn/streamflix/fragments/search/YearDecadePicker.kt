package com.streamflixreborn.streamflix.fragments.search

import android.app.AlertDialog
import android.content.Context
import java.util.Calendar

internal object YearDecadePicker {
    fun groups(last: Int): List<List<Int>> =
        (last downTo 1888).groupBy { it / 10 }.values.toList()

    fun show(context: Context, title: String, selected: Int?, onSelected: (Int?) -> Unit) {
        val decades = groups(Calendar.getInstance().get(Calendar.YEAR).coerceAtLeast(2026))
        val labels = listOf("Tutti gli anni") + decades.map { "${it.last()}–${it.first()}" }
        AlertDialog.Builder(context).setTitle(title)
            .setItems(labels.toTypedArray()) { _, index ->
                if (index == 0) onSelected(null)
                else {
                    val years = decades[index - 1]
                    AlertDialog.Builder(context).setTitle(labels[index])
                        .setSingleChoiceItems(years.map(Int::toString).toTypedArray(), years.indexOf(selected)) { d, i ->
                            d.dismiss()
                            onSelected(years[i])
                        }.setNegativeButton("Indietro") { _, _ -> show(context, title, selected, onSelected) }
                        .show()
                }
            }.setNegativeButton("Annulla", null).show()
    }
}
