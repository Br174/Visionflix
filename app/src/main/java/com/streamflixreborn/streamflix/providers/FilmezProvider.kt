package com.streamflixreborn.streamflix.providers

import com.tanasi.retrofit_jsoup.converter.JsoupConverterFactory
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.Show
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.DnsResolver
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Url
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Filmez native catalogue engine.
 *
 * The catalogue/detail parser is specific to filmz.club. Only the MaxStream
 * link resolver is shared with the existing extractor stack, because it is a
 * media-host resolver rather than a catalogue/provider engine.
 */
object FilmezProvider : EndpointManagedProvider {
    override val name = "Filmez"
    override val builtInBaseUrl = "https://filmez.club"
    override val baseUrl: String
        get() = ProviderEndpointRegistry.effectiveBaseUrl(name, builtInBaseUrl)
    override val logo: String
        get() = baseUrl.trimEnd('/') + "/wp-content/uploads/2022/11/favicon_filmez.jpg"
    override val language = "it"

    private interface Service {
        @GET
        suspend fun page(@Url url: String): Document

        companion object {
            fun build(root: String): Service {
                val client = OkHttpClient.Builder()
                    .dns(DnsResolver.doh)
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .readTimeout(25, TimeUnit.SECONDS)
                    .build()
                return Retrofit.Builder()
                    .baseUrl(root.trimEnd('/') + "/")
                    .addConverterFactory(JsoupConverterFactory.create())
                    .client(client)
                    .build()
                    .create(Service::class.java)
            }
        }
    }

    private var serviceRoot: String? = null
    private var serviceCache: Service? = null

    @get:Synchronized
    private val service: Service
        get() {
            if (serviceCache == null || serviceRoot != baseUrl) {
                serviceCache = Service.build(baseUrl)
                serviceRoot = baseUrl
            }
            return serviceCache!!
        }

    override fun onEndpointSelectionChanged() {
        serviceRoot = null
        serviceCache = null
    }

    private fun absolute(raw: String): String {
        val value = raw.trim()
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:" + value
            value.startsWith("/") -> baseUrl.trimEnd('/') + value
            else -> baseUrl.trimEnd('/') + "/" + value.trimStart('/')
        }
    }

    private fun cardTitle(anchor: Element): String =
        anchor.text().trim().ifBlank {
            anchor.closest("article,li,.item,.movie,.post")?.text()?.trim().orEmpty()
        }.replace(Regex("\\s+"), " ").trim()

    private fun parseCards(doc: Document): List<Movie> {
        val seen = linkedSetOf<String>()
        return doc.select("a[href*='/film/'], article a[href], .item a[href], .movie a[href]")
            .mapNotNull { anchor ->
                val url = absolute(anchor.attr("href")).substringBefore('#')
                val title = cardTitle(anchor)
                if (!url.contains("/film/") || title.length < 2 || !url.startsWith(baseUrl.trimEnd('/'))) return@mapNotNull null
                if (!seen.add(url)) return@mapNotNull null
                val rawImage = anchor.selectFirst("img")?.let {
                    it.attr("data-src").ifBlank { it.attr("data-lazy-src") }.ifBlank { it.attr("src") }
                }.orEmpty()
                Movie(id = url, title = title, poster = if (rawImage.isBlank()) "" else absolute(rawImage), providerName = name)
            }
    }

    override suspend fun getHome(): List<Category> {
        val films = parseCards(service.page(baseUrl.trimEnd('/') + "/")).take(40)
        return if (films.isEmpty()) emptyList() else listOf(Category("Film · Filmez", films))
    }

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (page < 1) return emptyList()
        if (query.isBlank()) return if (page == 1) getHome().flatMap { it.list } else emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val suffix = if (page == 1) "" else "&paged=" + page
        return parseCards(service.page(baseUrl.trimEnd('/') + "/?s=" + encoded + suffix))
    }

    override suspend fun getMovies(page: Int): List<Movie> =
        if (page == 1) parseCards(service.page(baseUrl.trimEnd('/') + "/")) else
            parseCards(service.page(baseUrl.trimEnd('/') + "/page/" + page + "/"))

    override suspend fun getTvShows(page: Int): List<TvShow> = emptyList()

    private suspend fun details(id: String): Document = service.page(absolute(id))

    private fun titleOf(doc: Document, fallback: String): String =
        doc.selectFirst("h1, .entry-title, meta[property=og:title]")?.let {
            it.attr("content").ifBlank { it.text() }.trim()
        }?.ifBlank { null } ?: fallback

    override suspend fun getMovie(id: String): Movie {
        val doc = details(id)
        val title = titleOf(doc, "Filmez")
        val poster = doc.selectFirst("meta[property=og:image], .post-thumbnail img, article img")?.let {
            absolute(it.attr("content").ifBlank { it.attr("src") })
        }.orEmpty()
        val overview = doc.selectFirst("meta[name=description], .entry-content p, .description")?.let {
            it.attr("content").ifBlank { it.text() }.trim()
        }.orEmpty()
        return Movie(id = id, title = title, poster = poster, overview = overview, providerName = name)
    }

    override suspend fun getTvShow(id: String): TvShow =
        throw UnsupportedOperationException("Filmez è un catalogo film")

    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = emptyList()

    override suspend fun getGenre(id: String, page: Int): Genre =
        Genre(id = id, name = "Filmez", shows = search(id, page).filterIsInstance<Show>())

    override suspend fun getPeople(id: String, page: Int): People =
        People(id = id, name = "Filmez", filmography = emptyList())

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val doc = details(id)
        val links = linkedSetOf<String>()
        doc.select("a[href], iframe[src], [data-src]").forEach { element ->
            val raw = element.attr("href").ifBlank {
                element.attr("data-src").ifBlank { element.attr("src") }
            }
            val url = raw.trim()
            if (url.contains("uprot.net", true) || url.contains("maxstream", true)) links.add(url)
        }
        return links.mapIndexed { index, link ->
            Video.Server(
                id = link,
                name = "Filmez · Server " + (index + 1),
                src = link,
            )
        }
    }

    override suspend fun getVideo(server: Video.Server): Video {
        val resolved = if (server.src.contains("uprot.net", true)) {
            CB01Provider.resolveMaxstreamUrl(server.src)
        } else server.src
        return Extractor.extract(resolved?.takeIf { it.isNotBlank() } ?: server.src, server)
    }
}
