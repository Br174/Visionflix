package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video

/**
 * Named CineSearch entry backed by an existing, compatible native engine.
 *
 * The alias is intentionally separate in the provider registry/UI while all
 * catalogue, server and extractor work remains owned by the native delegate.
 */
class CineSearchAliasProvider(
    override val name: String,
    private val delegate: Provider,
    private val configuredLogo: String? = null,
) : Provider {
    override val baseUrl: String get() = delegate.baseUrl
    override val logo: String get() = configuredLogo ?: delegate.logo
    override val language: String get() = delegate.language

    override suspend fun getHome(): List<Category> = delegate.getHome()
    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> =
        delegate.search(query, page)
    override suspend fun getMovies(page: Int): List<Movie> = delegate.getMovies(page)
    override suspend fun getTvShows(page: Int): List<TvShow> = delegate.getTvShows(page)
    override suspend fun getMovie(id: String): Movie = delegate.getMovie(id)
    override suspend fun getTvShow(id: String): TvShow = delegate.getTvShow(id)
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> =
        delegate.getEpisodesBySeason(seasonId)
    override suspend fun getGenre(id: String, page: Int): Genre =
        delegate.getGenre(id, page)
    override suspend fun getPeople(id: String, page: Int): People =
        delegate.getPeople(id, page)
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> =
        delegate.getServers(id, videoType)
    override suspend fun getVideo(server: Video.Server): Video =
        delegate.getVideo(server)
}
