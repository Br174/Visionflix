package com.streamflixreborn.streamflix.utils

import android.app.Dialog
import android.graphics.Color
import android.view.*
import android.widget.*
import androidx.fragment.app.Fragment
import androidx.lifecycle.*
import com.bumptech.glide.Glide
import com.streamflixreborn.streamflix.R
import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.utils.TMDb3.w500
import kotlinx.coroutines.*
import java.util.Calendar

internal class CrewPanel {
    data class Member(val id: Int, val name: String, val photo: String?, val department: String, val job: String)
    private var members: List<Member>? = null
    private var expanded: String? = null
    private var returning: Int? = null
    private val departments = mapOf("Camera" to "Fotografia e riprese", "Sound" to "Musica e suono",
        "Directing" to "Regia", "Art" to "Scenografia", "Costume & Make-Up" to "Costumi e trucco",
        "Writing" to "Scrittura", "Lighting" to "Illuminazione", "Editing" to "Montaggio",
        "Visual Effects" to "Effetti visivi", "Production" to "Produzione", "Crew" to "Altre collaborazioni")
    private val jobs = mapOf("Director" to "Regista", "Screenplay" to "Sceneggiatura", "Writer" to "Sceneggiatore",
        "Director of Photography" to "Direttore della fotografia", "Camera Operator" to "Operatore di macchina",
        "First Assistant Director" to "Primo aiuto regista", "Assistant Director" to "Aiuto regista",
        "Still Photographer" to "Fotografo di scena", "Editor" to "Montaggio", "Producer" to "Produttore",
        "Executive Producer" to "Produttore esecutivo", "Co-Producer" to "Coproduttore", "Story" to "Soggetto",
        "Original Music Composer" to "Musiche originali", "Music" to "Musiche", "Sound" to "Suono",
        "Costume Design" to "Costumi", "Production Design" to "Scenografia", "Art Direction" to "Direzione artistica",
        "Set Decoration" to "Arredamento", "Makeup Artist" to "Trucco", "Hairstylist" to "Acconciature",
        "Visual Effects Supervisor" to "Supervisore effetti visivi", "Casting" to "Casting",
        "Stunt Coordinator" to "Coordinatore stunt", "Stunt Double" to "Controfigura", "Gaffer" to "Capo elettricista")

    private suspend fun load(show: Show): List<Member> {
        val lang = "it-IT"
        if (show is Movie) {
            val year = show.released?.get(Calendar.YEAR)
            val exact = DirectorCredits.catalogMovieId(show.id) ?: DirectorCredits.directedMovieId(show.id)
                ?: TrailerPreviewPolicy.verifiedTmdbId(show.providerName,show.id)
            val id = exact ?: TmdbUtils.findBestMovieMatch(show.title,year,lang)?.id ?: return emptyList()
            val d = TMDb3.Movies.details(id, listOf(TMDb3.Params.AppendToResponse.Movie.CREDITS,
                TMDb3.Params.AppendToResponse.Movie.EXTERNAL_IDS), lang)
            if (exact == null && !VisionMetadataPolicy.sameTitle(show.imdbId,d.externalIds?.imdbId,
                show.title,d.title,year,d.releaseDate?.take(4)?.toIntOrNull())) return emptyList()
            return d.credits?.crew.orEmpty().map { Member(it.id,it.name,it.profilePath?.w500,
                it.department?.value ?: "Crew",it.job.orEmpty()) }
        }
        if (show !is TvShow) return emptyList()
        val year = show.released?.get(Calendar.YEAR)
        val exact = DirectorCredits.catalogTvId(show.id) ?: TrailerPreviewPolicy.verifiedTmdbId(show.providerName,show.id)
        val id = exact ?: TmdbUtils.findBestTvMatch(show.title,year,lang)?.id ?: return emptyList()
        val d = TMDb3.TvSeries.details(id, listOf(TMDb3.Params.AppendToResponse.Tv.AGGREGATE_CREDITS,
            TMDb3.Params.AppendToResponse.Tv.EXTERNAL_IDS, TMDb3.Params.AppendToResponse.Tv.CREDITS),lang)
        if (exact == null && !VisionMetadataPolicy.sameTitle(show.imdbId,d.externalIds?.imdbId,
            show.title,d.name,year,d.firstAirDate?.take(4)?.toIntOrNull())) return emptyList()
        return d.aggregateCredits?.crew.orEmpty().flatMap { c ->
            c.jobs.orEmpty().map { Member(c.id,c.name,c.profilePath?.w500,c.department?.value ?: "Crew",it.job.orEmpty()) }
        }.ifEmpty { d.credits?.crew.orEmpty().map { Member(it.id,it.name,it.profilePath?.w500,
            it.department?.value ?: "Crew",it.job.orEmpty()) } }
    }

    fun bind(fragment: Fragment, button: TextView, show: Show, open: (People) -> Unit) {
        val owner = fragment.viewLifecycleOwner
        val context = button.context
        fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
        fun showPanel(list: List<Member>) {
            if (list.isEmpty()) {
                Toast.makeText(context,"Troupe non disponibile per questo titolo",Toast.LENGTH_SHORT).show()
                return
            }
            val dialog = Dialog(context, android.R.style.Theme_Material_Dialog_NoActionBar)
            val scroll = ScrollView(context)
            val body = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.rgb(21,30,40))
                setPadding(dp(12),dp(10),dp(12),dp(16))
            }
            scroll.addView(body)
            dialog.setContentView(scroll)
            val groups = list.groupBy {
                if (it.job.startsWith("Stunt")) "Stunt e controfigure" else departments[it.department] ?: "Altre collaborazioni"
            }.toSortedMap()
            fun draw(focus: String?, person: Int?) {
                body.removeAllViews()
                var target: View? = null
                fun row(title: String, action: () -> Unit) = Button(context).apply {
                    isAllCaps = false
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    text = title
                    setTextColor(Color.WHITE)
                    setOnClickListener { action() }
                    body.addView(this, -1, -2)
                }
                val close = row("Troupe                         ✕   Chiudi") { dialog.dismiss() }
                for ((name, records) in groups) {
                    val people = records.groupBy { it.id }
                    val header = row((if (expanded == name) "▾  " else "▸  ") + name + " (" + people.size + ")") {
                        expanded = if (expanded == name) null else name
                        draw(name,null)
                    }
                    header.setTextColor(0xff63decb.toInt())
                    if (name == focus) target = header
                    if (expanded != name) continue
                    for ((id, entries) in people) {
                        val member = entries.first()
                        val info = entries.map { jobs[it.job] ?: it.job }.distinct().joinToString(" · ")
                        val line = LinearLayout(context).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            isFocusable = true
                            isClickable = true
                            setPadding(dp(8),dp(6),dp(8),dp(6))
                            setOnFocusChangeListener { v, on -> v.setBackgroundColor(if (on) 0xff195754.toInt() else Color.TRANSPARENT) }
                            setOnClickListener {
                                if (!fragment.isResumed) return@setOnClickListener
                                returning = id
                                dialog.dismiss()
                                open(People(DirectorCredits.actorIdentity(id), member.name, member.photo))
                            }
                        }
                        val avatar = ImageView(context)
                        line.addView(avatar,dp(42),dp(42))
                        Glide.with(fragment).load(member.photo).placeholder(R.drawable.ic_person_placeholder).circleCrop().into(avatar)
                        line.addView(TextView(context).apply {
                            setPadding(dp(10),0,0,0)
                            setTextColor(Color.WHITE)
                            text = member.name + "\n" + info
                        })
                        body.addView(line,-1,-2)
                        if (person == id) target = line
                    }
                }
                val selected = target ?: body.getChildAt(1) ?: close
                selected.post { selected.requestFocus() }
            }
            dialog.show()
            dialog.window?.apply {
                setGravity(Gravity.END)
                setLayout(minOf(dp(390),context.resources.displayMetrics.widthPixels),-1)
            }
            val observer = object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) { dialog.dismiss() }
            }
            owner.lifecycle.addObserver(observer)
            dialog.setOnDismissListener {
                owner.lifecycle.removeObserver(observer)
                if (returning == null && button.isShown) button.requestFocus()
            }
            draw(expanded,returning)
            returning = null
        }
        button.visibility = View.VISIBLE
        button.isFocusable = true
        val normalText = button.textColors
        val normalBackground = button.background
        button.setOnFocusChangeListener { view, focused ->
            if (focused) {
                view.background = android.graphics.drawable.ColorDrawable(Color.parseColor("#63DECB"))
                button.setTextColor(Color.BLACK)
            } else {
                view.background = normalBackground
                button.setTextColor(normalText)
            }
        }
        button.setOnClickListener {
            if (button.tag == true) return@setOnClickListener
            button.tag = true
            button.text = "Caricamento…"
            owner.lifecycleScope.launch {
                try {
                    val list = members ?: withContext(Dispatchers.IO) { load(show).filter { it.id > 0 && it.name.isNotBlank() } }
                    members = list
                    if (fragment.isResumed) showPanel(list)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { Toast.makeText(context,"Troupe non disponibile. Riprova.",Toast.LENGTH_SHORT).show() }
                finally { button.tag = false; button.text = "Troupe ▾" }
            }
        }
        if (returning != null) button.post { if (returning != null && button.isAttachedToWindow) button.performClick() }
    }
}
