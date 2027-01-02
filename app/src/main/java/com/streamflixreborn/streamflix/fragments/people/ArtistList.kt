package com.streamflixreborn.streamflix.fragments.people

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Show
import com.streamflixreborn.streamflix.models.TvShow
import java.util.Calendar
import java.util.Locale
import kotlin.math.ln

internal enum class ArtistRole(val label: String) {
    ALL("Tutti i titoli"), ACT("Recitazione"), DIRECT("Regia"), WRITE("Scrittura"),
    PRODUCE("Produzione"), VOICE("Doppiaggio"), CAMEO("Camei"), LEAD("Protagonista"), SUPPORT("Non protagonista"), CREW("Troupe")
}
internal enum class ArtistKind(val label: String) {
    ALL("Tutti i tipi"), FILM("Film"), SERIES("Serie TV"), ANIMATION("Cartoni e animazione"),
    DOCUMENTARY("Documentari"), FOREIGN("Produzioni estere")
}
internal enum class ArtistSort(val label: String) {
    NEW("Più recenti"), OLD("Più vecchi"), POPULAR("Più popolari"),
    BEST("Miglior valutazione"), NAME("Titolo A–Z"), IMPORTANT("Più importanti"), AWARDS("Premiati")
}

internal data class ArtistCredit(
    val roles: Set<ArtistRole> = emptySet(), val popularity: Double = 0.0,
    val votes: Int = 0, val order: Int? = null, val genres: Set<Int> = emptySet(), val tmdb: Int? = null
) {
    fun merge(other: ArtistCredit) = ArtistCredit(roles + other.roles,
        maxOf(popularity, other.popularity), maxOf(votes, other.votes),
        listOfNotNull(order, other.order).minOrNull(), genres + other.genres, tmdb ?: other.tmdb)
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
        if (Regex("""(?:^|[(\[])\s*(cameo|extra|comparsa|bit part|minor role|supporting actor|supporting actress|supporting role|non protagonista|ruolo secondario)\s*(?:$|[)\]])""").containsMatchIn(name))
            roles.add(ArtistRole.SUPPORT)
        if (Regex("""(?:^|[(\[])\s*(protagonista|ruolo principale|lead role|leading actor|leading actress|lead actor|lead actress|main role|co-lead)\s*(?:$|[)\]])""").containsMatchIn(name))
            roles.add(ArtistRole.LEAD)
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

    fun select(items: List<Show>, credits: Map<String, ArtistCredit>, role: ArtistRole, sort: ArtistSort, kind: ArtistKind = ArtistKind.ALL, facts: FilmFacts = FilmFacts()): List<Show> {
        val titles = items.distinctBy { it.artistKey() }.filter {
            val c = credits[it.artistKey()]
            val key = (if (it is Movie) "m" else "s") + c?.tmdb
            val match = when (role) {
                ArtistRole.ALL -> true
                ArtistRole.LEAD, ArtistRole.SUPPORT -> {
                    val lead = c?.roles?.contains(ArtistRole.LEAD) == true || key in facts.leads
                    val support = c?.roles?.contains(ArtistRole.SUPPORT) == true || key in facts.support
                    c != null && ArtistRole.ACT in c.roles && 99 !in c.genres &&
                        (lead xor support) && (lead == (role == ArtistRole.LEAD))
                }
                else -> c?.roles?.contains(role) == true
            }
            match &&
                (sort != ArtistSort.AWARDS || key in facts.awards) &&
                when (kind) {
                    ArtistKind.ALL -> true
                    ArtistKind.FILM -> it is Movie
                    ArtistKind.SERIES -> it is TvShow
                    ArtistKind.ANIMATION -> c?.genres?.contains(16) == true
                    ArtistKind.DOCUMENTARY -> c?.genres?.contains(99) == true
                    ArtistKind.FOREIGN -> key in facts.foreign
                }
        }
        val alpha = compareBy<Show> { it.artistTitle.lowercase(Locale.ITALIAN) }.thenBy { it.artistKey() }
        val by = when (sort) {
            ArtistSort.OLD -> compareBy<Show> { it.artistDate?.timeInMillis ?: Long.MAX_VALUE }
            ArtistSort.AWARDS, ArtistSort.NEW -> compareByDescending<Show> { it.artistDate?.timeInMillis ?: Long.MIN_VALUE }
            ArtistSort.POPULAR -> compareByDescending<Show> { credits[it.artistKey()]?.popularity ?: 0.0 }
            ArtistSort.BEST -> compareByDescending<Show> { it.artistScore }
            ArtistSort.IMPORTANT -> {
                val ranks = ranked(titles, credits).mapIndexed { i, t -> t.artistKey() to i }.toMap()
                compareBy<Show> { ranks[it.artistKey()] ?: Int.MAX_VALUE }
            }
            ArtistSort.NAME -> return titles.sortedWith(alpha)
        }
        return titles.sortedWith(by.then(alpha))
    }

    fun featured(items: List<Show>, credits: Map<String, ArtistCredit>): List<Movie> {
        return ranked(items.filterIsInstance<Movie>().distinctBy { it.id }, credits).filterIsInstance<Movie>().take(10)
    }

    private fun ranked(items: List<Show>, credits: Map<String, ArtistCredit>): List<Show> {
        val films = items.filter { credits.containsKey(it.artistKey()) }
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
        }
    }
}

/** Scoped to one artist visit. Preserve the poster and order even on partial refresh. */
internal class ArtistWall {
    private var current = emptyList<Show>()
    fun reset() { current = emptyList() }

    fun reconcile(input: List<Show>): List<Show> {
        val remaining = input.associateByTo(linkedMapOf()) { it.artistKey() }
        val kept = current.map { previous ->
            val incoming = remaining.remove(previous.artistKey()) ?: return@map previous
            val cover = previous.artistPoster?.takeIf { it.isNotBlank() } ?: incoming.artistPoster
            when (incoming) {
                is Movie -> incoming.copy(poster = cover)
                is TvShow -> incoming.copy(poster = cover)
            }
        }
        current = kept + remaining.values.map { when (it) {
            is Movie -> it.copy()
            is TvShow -> it.copy()
        } }
        return current
    }
}
