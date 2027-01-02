package com.streamflixreborn.streamflix.utils

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.utils.TMDb3.w500
import com.streamflixreborn.streamflix.utils.TMDb3.original

/**
 * One canonical director role for the poster row and person filmography.
 * Only TMDb credits explicitly marked Director are promoted to this role.
 * Source-only names are retained by the existing director text fallback.
 */
internal object DirectorCredits {
    private const val PERSON_PREFIX = "tmdb-director:"
    private const val MOVIE_PREFIX = "tmdb-directed-movie:"

    fun directorPersonId(id: String): Int? =
        id.takeIf { it.startsWith(PERSON_PREFIX) }
            ?.removePrefix(PERSON_PREFIX)?.toIntOrNull()?.takeIf { it > 0 }

    // Preserve the metadata authority of a card across nested person/film hops.
    // Provider-native IDs must never be sent to TMDb and vice versa.
    private const val ACTOR_PREFIX = "tmdb-actor:"
    private const val CATALOG_MOVIE_PREFIX = "tmdb-movie:"
    private const val CATALOG_TV_PREFIX = "tmdb-tv:"

    fun actorPersonId(id: String): Int? = id.removePrefix(ACTOR_PREFIX)
        .takeIf { id.startsWith(ACTOR_PREFIX) }?.toIntOrNull()?.takeIf { it > 0 }

    fun catalogMovieId(id: String): Int? = id.removePrefix(CATALOG_MOVIE_PREFIX)
        .takeIf { id.startsWith(CATALOG_MOVIE_PREFIX) }?.toIntOrNull()?.takeIf { it > 0 }

    fun catalogTvId(id: String): Int? = id.removePrefix(CATALOG_TV_PREFIX)
        .takeIf { id.startsWith(CATALOG_TV_PREFIX) }?.toIntOrNull()?.takeIf { it > 0 }

    fun actorIdentity(id: Int): String = ACTOR_PREFIX + id

    fun preserveCatalogFilmography(shows: List<com.streamflixreborn.streamflix.models.Show>)
        : List<com.streamflixreborn.streamflix.models.Show> = shows.map { item ->
        when (item) {
            is Movie -> item.copy(id = CATALOG_MOVIE_PREFIX + item.id)
            is com.streamflixreborn.streamflix.models.TvShow ->
                item.copy(id = CATALOG_TV_PREFIX + item.id)
        }
    }

    fun directedMovieId(id: String): Int? =
        id.takeIf { it.startsWith(MOVIE_PREFIX) }
            ?.removePrefix(MOVIE_PREFIX)?.toIntOrNull()?.takeIf { it > 0 }

    fun creditedCast(credits: TMDb3.Credits?): List<People> {
        val writers = credits?.crew.orEmpty().filter {
            it.id > 0 && it.job?.lowercase() in setOf("writer","screenplay","teleplay","co-writer")
        }.distinctBy { it.id }
        val actors = credits?.cast.orEmpty().groupBy { it.id }
        val ids = (writers.map { it.id } + actors.keys).distinct()
        val byId = writers.associateBy { it.id }
        return ids.mapNotNull { id ->
            val w = byId[id]
            val a = actors[id]?.firstOrNull()
            val name = w?.name ?: a?.name ?: return@mapNotNull null
            val roles = listOfNotNull(if (w != null) "Sceneggiatore" else null) +
                actors[id].orEmpty().mapNotNull { it.character?.trim()?.takeIf(String::isNotBlank) }.distinct()
            People(actorIdentity(id), name, (w?.profilePath ?: a?.profilePath)?.w500,
                creditLabel = roles.joinToString(" · ").ifBlank { null })
        }
    }

    fun directorTiles(crew: List<TMDb3.Crew>?): List<People> =
        crew.orEmpty().asSequence()
            .filter { it.job.equals("Director", ignoreCase = true) }
            .filter { it.id > 0 && it.name.isNotBlank() }
            .distinctBy { it.id }
            .map {
                People(
                    id = PERSON_PREFIX + it.id,
                    name = it.name,
                    image = it.profilePath?.w500,
                )
            }.toList()

    fun reconcileWithSource(
        sourceDirectors: List<People>,
        verifiedDirectors: List<People>,
    ): List<People> {
        if (sourceDirectors.isEmpty()) return verifiedDirectors
        // A fuzzy movie-title match must not relabel an unrelated film's crew.
        val sourceNames = sourceDirectors.map { it.name.trim().lowercase(java.util.Locale.ROOT) }
            .filter { it.isNotBlank() }.toSet()
        if (sourceNames.isEmpty()) return emptyList()
        return verifiedDirectors.filter {
            it.name.trim().lowercase(java.util.Locale.ROOT) in sourceNames
        }
    }

    fun matchesSourceMovie(
        sourceImdb: String?,
        catalogImdb: String?,
        sourceYear: Int?,
        catalogYear: Int?,
    ): Boolean {
        val knownImdb = sourceImdb?.trim().orEmpty()
        if (knownImdb.isNotEmpty() && !knownImdb.equals(catalogImdb?.trim(), ignoreCase = true)) {
            return false
        }
        if (sourceYear != null && catalogYear != null &&
            kotlin.math.abs(sourceYear - catalogYear) > 1) return false
        return true
    }

    fun castFirst(directors: List<People>, actors: List<People>): List<People> {
        val verified = directors.filter { directorPersonId(it.id) != null }
            .distinctBy { directorPersonId(it.id) }
        if (verified.isEmpty()) return actors
        val directorIds = verified.mapNotNull { directorPersonId(it.id) }.toSet()
        // Preserve the actors' original billing order; avoid dual-role duplicates.
        return verified + actors.filterNot { actor ->
            actor.id.toIntOrNull()?.let(directorIds::contains) == true
        }
    }

    fun directedMovies(credits: List<TMDb3.Person.Credit.Movie>?): List<Movie> =
        credits.orEmpty().asSequence()
            .filter { it.job.equals("Director", ignoreCase = true) && it.id > 0 }
            .filter { !it.adult }
            .distinctBy { it.id }
            .map {
                Movie(
                    id = MOVIE_PREFIX + it.id,
                    title = it.title?.takeIf(String::isNotBlank)
                        ?: it.originalTitle.orEmpty(),
                    overview = it.overview,
                    released = it.releaseDate?.takeIf { date -> date.isNotBlank() },
                    rating = it.voteAverage.toDouble(),
                    poster = it.posterPath?.w500,
                    banner = it.backdropPath?.original,
                )
            }
            .filter { it.title.isNotBlank() }
            .sortedByDescending { it.released?.timeInMillis ?: Long.MIN_VALUE }
            .toList()
}
