package com.streamflixreborn.streamflix.fragments.people

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.*
import com.bumptech.glide.Glide
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Show
import java.util.Calendar

class ArtistPanel @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    private val accent = Color.rgb(99, 222, 203)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun surface() = StateListDrawable().apply {
        fun shape(active: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(if (active) Color.rgb(17, 91, 87) else Color.rgb(37, 46, 57))
            setStroke(dp(2), if (active) accent else Color.TRANSPARENT)
        }
        addState(intArrayOf(android.R.attr.state_pressed), shape(true))
        addState(intArrayOf(android.R.attr.state_focused), shape(true))
        addState(intArrayOf(), shape(false))
    }
    private fun dropdown() = label("", 14f).apply {
        isFocusable = true
        isClickable = true
        background = surface()
        setPadding(dp(10), 0, dp(10), 0)
        setTypeface(null, Typeface.BOLD)
    }
    private val heading = label("I film più importanti", 15f)
    private val strip = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFocusable = false
    }
    private val cards = LinearLayout(context)
    private val role = dropdown()
    private val sort = dropdown()
    private var bound = ""
    init {
        orientation = VERTICAL
        heading.setTypeface(null, Typeface.BOLD)
        addView(heading, LayoutParams(-1, dp(28)))
        strip.addView(cards)
        addView(strip, LayoutParams(-1, -2))
        val row = LinearLayout(context)
        row.addView(role, LayoutParams(0, -1, 1.08f).apply { marginEnd = dp(6) })
        row.addView(sort, LayoutParams(0, -1, 1f))
        addView(row, LayoutParams(-1, dp(48)).apply { topMargin = dp(8); bottomMargin = dp(6) })
    }

    private fun choose(title: String, labels: List<String>, index: Int, select: (Int) -> Unit) {
        AlertDialog.Builder(context).setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), index) { dialog, selected ->
                dialog.dismiss()
                select(selected)
            }.setNegativeButton("Annulla", null).show()
    }

    internal fun bind(model: PeopleViewModel, all: List<Show>, tv: Boolean,
                      open: (Movie) -> Unit, refresh: () -> Unit) {
        visibility = if (all.isEmpty()) GONE else VISIBLE
        val credits = model.credits
        val options = ArtistRole.values().mapNotNull { r ->
            val count = if (r == ArtistRole.ALL) all.size else
                all.count { credits[it.artistKey()]?.roles?.contains(r) == true }
            if (count > 0) r to (r.label + " (" + count + ")") else null
        }
        if (options.isEmpty()) return
        val orders = ArtistSort.values().filter { it != ArtistSort.POPULAR || credits.isNotEmpty() }
        fun update() {
            role.text = options.firstOrNull { it.first == model.role }?.second.orEmpty() + "  ▾"
            sort.text = model.sort.label + "  ▾"
            role.contentDescription = "Ruolo, " + role.text
            sort.contentDescription = "Ordina per " + model.sort.label
        }
        update()
        role.setOnClickListener {
            choose("Ruolo", options.map { it.second }, options.indexOfFirst { it.first == model.role }) {
                model.role = options[it].first
                update()
                refresh()
            }
        }
        sort.setOnClickListener {
            choose("Ordina per", orders.map { it.label }, orders.indexOf(model.sort)) {
                model.sort = orders[it]
                update()
                refresh()
            }
        }
        val picks = ArtistList.featured(all, credits)
        heading.visibility = if (picks.isEmpty()) GONE else VISIBLE
        strip.visibility = heading.visibility
        val signature = picks.joinToString("|") { it.id + it.poster }
        if (signature == bound) return
        bound = signature
        cards.removeAllViews()
        picks.forEachIndexed { index, film ->
            val card = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = surface()
                isFocusable = true
                setPadding(dp(4), dp(4), dp(6), dp(4))
                setOnClickListener {
                    model.stripFocus = index
                    model.stripOffset = strip.scrollX
                    open(film)
                }
            }
            val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            card.addView(image, LayoutParams(dp(42), dp(63)))
            Glide.with(context).load(film.poster).centerCrop().into(image)
            val info = LinearLayout(context).apply { orientation = VERTICAL }
            val year = film.released?.get(Calendar.YEAR)?.toString().orEmpty()
            val tags = credits[film.artistKey()]?.roles.orEmpty().joinToString(" · ") { it.label }
            info.addView(label(film.title, 13f).apply { maxLines = 2; setTypeface(null, Typeface.BOLD) })
            info.addView(label(listOf(year, tags).filter { it.isNotBlank() }.joinToString(" · "), 11f, accent))
            card.contentDescription = listOf(film.title, year, tags).joinToString(", ")
            card.addView(info, LayoutParams(0, -2, 1f).apply { marginStart = dp(7) })
            cards.addView(card, LayoutParams(dp(if (tv) 194 else 175), dp(72)).apply { marginEnd = dp(8) })
        }
        strip.setOnScrollChangeListener { _, x, _, _, _ -> model.stripOffset = x }
        strip.post {
            strip.scrollTo(model.stripOffset, 0)
            if (tv && model.stripFocus >= 0) {
                cards.getChildAt(model.stripFocus)?.requestFocus()
                model.stripFocus = -1
            }
        }
    }
}
