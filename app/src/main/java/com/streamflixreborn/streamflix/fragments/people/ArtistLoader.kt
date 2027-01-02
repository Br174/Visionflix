package com.streamflixreborn.streamflix.fragments.people

import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.utils.TMDb3
import com.streamflixreborn.streamflix.utils.TMDb3.w500
import com.streamflixreborn.streamflix.utils.TMDb3.original
import com.streamflixreborn.streamflix.utils.DirectorCredits
import java.util.Calendar

internal data class ArtistPage(val person: People, val credits: Map<String, ArtistCredit>)

internal object ArtistLoader {
    suspend fun identify(name: String?, image: String?, language: String): Int? {
        val query = name?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val candidates = TMDb3.Search.multi(query, includeAdult = false, language = language)
            .results.filterIsInstance<TMDb3.Person>()
            .filter { !it.adult && it.id > 0 && query.equals(it.name.trim(), true) }.distinctBy { it.id }
        val photo = image?.substringBefore('?')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        val samePhoto = candidates.filter { photo != null && it.profilePath?.substringAfterLast('/') == photo }
        return (samePhoto.singleOrNull() ?: candidates.singleOrNull())?.id
    }

    private fun identity(item: Show) = Triple(item is Movie, item.artistTitle.trim().lowercase(),
        item.artistDate?.get(Calendar.YEAR))

    suspend fun load(id: String, personId: Int, language: String, rawIds: Boolean, native: People?): ArtistPage {
        val person = TMDb3.People.details(personId, listOf(
            TMDb3.Params.AppendToResponse.Person.MOVIE_CREDITS,
            TMDb3.Params.AppendToResponse.Person.TV_CREDITS), language)
        require(person.id == personId && !person.adult)
        val titles = linkedMapOf<String, Show>()
        val roles = mutableMapOf<String, ArtistCredit>()
        fun add(item: Show, credit: ArtistCredit) {
            if (item.artistTitle.isBlank()) return
            val key = item.artistKey()
            if (key !in titles) titles[key] = item
            roles[key] = roles[key]?.merge(credit) ?: credit
        }
        fun movie(c: TMDb3.Person.Credit.Movie, cast: Boolean) {
            if (c.adult || c.id <= 0) return
            val role = if (cast) ArtistList.cast(c.character) else
                setOf(ArtistList.job(c.job, c.department == TMDb3.Person.Department.WRITING) ?: ArtistRole.CREW)
            val item = Movie(id = if (rawIds) c.id.toString() else "tmdb-movie:" + c.id,
                title = c.title?.takeIf { it.isNotBlank() } ?: c.originalTitle.orEmpty(),
                released = c.releaseDate?.takeIf { it.isNotBlank() }, overview = c.overview,
                rating = c.voteAverage.toDouble(), poster = c.posterPath?.w500, banner = c.backdropPath?.original)
            add(item, ArtistCredit(role, c.popularity.toDouble(), c.voteCount, if (cast) c.order else null, c.genreIds.orEmpty().toSet(), c.id))
        }
        fun series(c: TMDb3.Person.Credit.Tv, cast: Boolean) {
            if (c.adult || c.id <= 0) return
            val role = if (cast) ArtistList.cast(c.character) else
                setOf(ArtistList.job(c.job, c.department == TMDb3.Person.Department.WRITING) ?: ArtistRole.CREW)
            val item = TvShow(id = if (rawIds) c.id.toString() else "tmdb-tv:" + c.id,
                title = c.name?.takeIf { it.isNotBlank() } ?: c.originalName.orEmpty(),
                released = c.firstAirDate?.takeIf { it.isNotBlank() }, overview = c.overview,
                rating = c.voteAverage.toDouble(), poster = c.posterPath?.w500, banner = c.backdropPath?.original)
            add(item, ArtistCredit(role, c.popularity?.toDouble() ?: 0.0, c.voteCount, if (cast) c.order else null, c.genreIds.orEmpty().toSet(), c.id))
        }
        person.movieCredits?.cast.orEmpty().forEach { movie(it, true) }
        person.movieCredits?.crew.orEmpty().forEach { movie(it, false) }
        person.tvCredits?.cast.orEmpty().forEach { series(it, true) }
        person.tvCredits?.crew.orEmpty().forEach { series(it, false) }
        require(titles.isNotEmpty())
        // Use the provider's own link for an unambiguous title, format and year.
        val entries = native?.filmography.orEmpty().distinctBy { it.artistKey() }
        val byTitle = entries.groupBy(::identity)
        val matches = titles.values.groupBy(::identity)
        val finalCredits = mutableMapOf<String, ArtistCredit>()
        val list = titles.values.map { item ->
            val key = identity(item)
            val original = if (key.third != null && matches[key]?.size == 1) byTitle[key]?.singleOrNull() else null
            val chosen = original ?: item
            finalCredits[chosen.artistKey()] = roles.getValue(item.artistKey())
            chosen
        }
        val all = (list + entries).distinctBy { it.artistKey() }
        return ArtistPage(People(id, person.name, person.profilePath?.w500 ?: native?.image,
            person.biography?.takeIf { it.isNotBlank() } ?: native?.biography, person.placeOfBirth,
            person.birthday, person.deathday, all), finalCredits)
    }
}
