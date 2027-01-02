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
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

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
    private val role = dropdown()
    private val kind = dropdown()
    private val sort = dropdown()
    private var request: Job? = null
    init {
        orientation = HORIZONTAL
        listOf(role, kind, sort).forEachIndexed { index, control ->
            addView(control, LayoutParams(0, dp(46), 1f).apply {
                topMargin = dp(6)
                if (index > 0) marginStart = dp(5)
            })
        }
    }

    private fun choose(title: String, labels: List<String>, index: Int, select: (Int) -> Unit) {
        AlertDialog.Builder(context).setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), index) { dialog, selected ->
                dialog.dismiss()
                select(selected)
            }.setNegativeButton("Annulla", null).show()
    }

    internal fun bind(model: PeopleViewModel, all: List<Show>, tv: Boolean, refresh: () -> Unit) {
        visibility = if (all.isEmpty()) GONE else VISIBLE
        if (!tv) listOf(role,kind,sort).forEach {
            it.setPadding(dp(4),0,dp(4),0)
            it.textSize = 12f
            it.maxLines = 2
        }
        fun filtered(r: ArtistRole, k: ArtistKind, order: ArtistSort) =
            ArtistList.select(all, model.credits, r, order, k, model.facts ?: FilmFacts())
        fun update() {
            role.text = model.role.label + " ▾"
            kind.text = model.kind.label + " ▾"
            sort.text = model.sort.label + " ▾"
            role.contentDescription = "Ruolo, " + role.text
            kind.contentDescription = "Tipo, " + kind.text
            sort.contentDescription = "Ordina per " + model.sort.label
        }
        fun notifyUser(message: String) = Toast.makeText(context,message,Toast.LENGTH_SHORT).show()
        fun change(r: ArtistRole = model.role, k: ArtistKind = model.kind, order: ArtistSort = model.sort) {
            request?.cancel()
            request = findViewTreeLifecycleOwner()?.lifecycleScope?.launch {
                val part = r == ArtistRole.LEAD || r == ArtistRole.SUPPORT
                if ((k == ArtistKind.FOREIGN || order == ArtistSort.AWARDS || part) &&
                    model.facts == null && model.personId != null) {
                    val id = model.personId ?: return@launch
                    notifyUser("Verifica su Wikidata…")
                    try {
                        model.facts = FilmFacts.fetch(id, model.credits)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        notifyUser("Wikidata non disponibile. Riprova più tardi.")
                        if (!part || filtered(r,k,order).isEmpty()) return@launch
                    }
                }
                if (!isAttachedToWindow) return@launch
                if (filtered(r,k,order).isEmpty()) {
                    notifyUser("Nessun titolo confermato per questa combinazione")
                    return@launch
                }
                model.wall.reset()
                model.role = r
                model.kind = k
                model.sort = order
                update()
                refresh()
            }
        }
        update()
        role.setOnClickListener {
            val options = ArtistRole.values().filterNot { it == ArtistRole.CAMEO }.mapNotNull { r ->
                val count = filtered(r,model.kind,model.sort).size
                when {
                    (r == ArtistRole.LEAD || r == ArtistRole.SUPPORT) && model.kind != ArtistKind.DOCUMENTARY ->
                        r to (r.label + if (model.facts == null) "" else " ($count)")
                    count > 0 -> r to (r.label + " ($count)")
                    else -> null
                }
            }
            choose("Ruolo", options.map { it.second }, options.indexOfFirst { it.first == model.role }) {
                change(r = options[it].first)
            }
        }
        kind.setOnClickListener {
            val types = ArtistKind.values().filter { if (it == ArtistKind.FOREIGN) model.personId != null
                else filtered(model.role,it,model.sort).isNotEmpty() }
            choose("Tipo di contenuto", types.map { it.label }, types.indexOf(model.kind)) {
                change(k = types[it])
            }
        }
        sort.setOnClickListener {
            val orders = ArtistSort.values().filter { it != ArtistSort.AWARDS || model.personId != null }
            choose("Ordina per", orders.map { it.label }, orders.indexOf(model.sort)) {
                change(order = orders[it])
            }
        }
    }
    override fun onDetachedFromWindow() {
        request?.cancel()
        super.onDetachedFromWindow()
    }
}
