package com.streamflixreborn.streamflix.fragments.people

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Show
import com.streamflixreborn.streamflix.models.TvShow
import java.util.Calendar
import java.util.Locale
import kotlin.math.ln

internal enum class ArtistRole(val label: String) {
    ALL("Tutti i titoli"), ACT("Recitazione"), DIRECT("Regia"), WRITE("Scrittura"),
    PRODUCE("Produzione"), VOICE("Doppiaggio"), CAMEO("Camei e partecipazioni speciali")
}
internal enum class ArtistSort(val label: String) {
    NEW("Più recenti"), OLD("Più vecchi"), POPULAR("Più popolari"),
    BEST("Miglior valutazione"), NAME("Titolo A–Z")
}

internal data class ArtistCredit(
    val roles: Set<ArtistRole> = emptySet(), val popularity: Double = 0.0,
    val votes: Int = 0, val order: Int? = null
) {
    fun merge(other: ArtistCredit) = ArtistCredit(roles + other.roles,
        maxOf(popularity, other.popularity), maxOf(votes, other.votes),
        listOfNotNull(order, other.order).minOrNull())
}

internal fun Show.artistKey() = when (this) {
    is Movie -> "m:$id"
    is TvShow -> "s:$id"
}
internal val Show.artistTitle get() = when (this) { is Movie -> title; is TvShow -> title }
internal val Show.artistDate get() = when (this) { is Movie -> released; is TvShow -> released }
internal val Show.artistScore get() = when (this) { is Movie -> rating; is TvShow -> rating } ?: 0.0
internal val Show.artistPoster get() = when (this) { is Movie -> poster; is TvShow -> poster }

internal object ArtistList {
    fun cast(character: String?): Set<ArtistRole> {
        val name = character.orEmpty().lowercase()
        val roles = mutableSetOf(ArtistRole.ACT)
        if (Regex("""\b(voice|voce|doppiaggio)\b""").containsMatchIn(name)) roles.add(ArtistRole.VOICE)
        if (Regex("""\b(cameo|special appearance|partecipazione straordinaria)\b""").containsMatchIn(name))
            roles.add(ArtistRole.CAMEO)
        return roles
    }

    fun job(job: String?, writing: Boolean): ArtistRole? = when (job?.trim()?.lowercase()) {
        "director" -> ArtistRole.DIRECT
        "screenplay", "writer", "story", "teleplay", "dialogue", "adaptation", "co-writer" -> ArtistRole.WRITE
        "producer", "co-producer", "executive producer", "associate producer",
        "co-executive producer", "line producer", "supervising producer" -> ArtistRole.PRODUCE
        else -> if (writing && job?.lowercase() !in setOf("characters", "novel", "book", "original story"))
            ArtistRole.WRITE else null
    }

    fun select(items: List<Show>, credits: Map<String, ArtistCredit>, role: ArtistRole, sort: ArtistSort): List<Show> {
        val titles = items.distinctBy { it.artistKey() }.filter {
            role == ArtistRole.ALL || credits[it.artistKey()]?.roles?.contains(role) == true
        }
        val alpha = compareBy<Show> { it.artistTitle.lowercase(Locale.ITALIAN) }.thenBy { it.artistKey() }
        val by = when (sort) {
            ArtistSort.OLD -> compareBy<Show> { it.artistDate?.timeInMillis ?: Long.MAX_VALUE }
            ArtistSort.NEW -> compareByDescending<Show> { it.artistDate?.timeInMillis ?: Long.MIN_VALUE }
            ArtistSort.POPULAR -> compareByDescending<Show> { credits[it.artistKey()]?.popularity ?: 0.0 }
            ArtistSort.BEST -> compareByDescending<Show> { it.artistScore }
            ArtistSort.NAME -> return titles.sortedWith(alpha)
        }
        return titles.sortedWith(by.then(alpha))
    }

    fun featured(items: List<Show>, credits: Map<String, ArtistCredit>): List<Movie> {
        val films = items.filterIsInstance<Movie>().distinctBy { it.id }.filter { credits.containsKey(it.artistKey()) }
        val pop = films.maxOfOrNull { credits.getValue(it.artistKey()).popularity } ?: return emptyList()
        val votes = films.maxOf { credits.getValue(it.artistKey()).votes }
        return films.sortedByDescending {
            val c = credits.getValue(it.artistKey())
            val weight = when {
                ArtistRole.DIRECT in c.roles -> 1.0
                c.order != null && c.order >= 0 -> 1.0 / (1.0 + c.order * 0.25)
                else -> 0.5
            }
            0.30 * ln(1 + c.popularity) / ln(1 + pop.coerceAtLeast(1.0)) +
                0.25 * ln(1.0 + c.votes) / ln(1.0 + votes.coerceAtLeast(1)) +
                0.25 * it.artistScore / 10 + 0.20 * weight
        }.take(10)
    }
}
