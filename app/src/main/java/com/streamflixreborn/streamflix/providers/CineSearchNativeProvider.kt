package com.streamflixreborn.streamflix.providers

import com.tanasi.retrofit_jsoup.converter.JsoupConverterFactory
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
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

class CineSearchNativeProvider(
    override val name: String,
    override val baseUrl: String,
    private val searchPath: String = "/?s={query}",
    private val logoPath: String = "/favicon.ico",
    private val moviesOnly: Boolean = false,
) : Provider {
    val engineId: String = name.removePrefix("CineSearch ·").trim()
    override val logo: String get() = baseUrl.trimEnd('/') + logoPath
    override val language: String = "it"

    private interface SiteService {
        @GET
        suspend fun page(@Url url: String): Document

        companion object {
            fun build(baseUrl: String): SiteService {
                val client = OkHttpClient.Builder()
                    .readTimeout(30, TimeUnit.SECONDS)
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .dns(DnsResolver.doh)
                    .build()
                return Retrofit.Builder()
                    .baseUrl(baseUrl.trimEnd('/') + "/")
                    .addConverterFactory(JsoupConverterFactory.create())
                    .client(client)
                    .build()
                    .create(SiteService::class.java)
            }
        }
    }

    private val service = SiteService.build(baseUrl)

    private fun absolute(raw: String): String {
        val value = raw.trim()
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:" + value
            value.startsWith("/") -> baseUrl.trimEnd('/') + value
            value.isBlank() -> ""
            else -> baseUrl.trimEnd('/') + "/" + value
        }
    }

    private fun pageUrl(page: Int, query: String? = null): String {
        val encoded = query?.let { URLEncoder.encode(it, "UTF-8") }
        val path = if (encoded == null) {
            if (page <= 1) "/" else "/page/" + page + "/"
        } else {
            searchPath.replace("{query}", encoded).let { raw ->
                if (page <= 1) raw else raw.replaceFirst("/", "/page/" + page + "/")
            }
        }
        return absolute(path)
    }

    private fun parseItems(doc: Document): List<AppAdapter.Item> {
        val seen = linkedSetOf<String>()
        return doc.select("article a[href], .post-lst li a[href], .ml-item a[href], h2 a[href], h3 a[href], .entry-title a[href]")
            .mapNotNull { anchor ->
                val href = absolute(anchor.attr("href"))
                val title = anchor.text().trim().ifBlank {
                    anchor.closest("article,li,.ml-item")?.text()?.trim().orEmpty()
                }
                if (href.isBlank() || title.length < 2 || !href.startsWith(baseUrl.trimEnd('/'))) return@mapNotNull null
                if (!seen.add(href)) return@mapNotNull null
                val isTv = !moviesOnly && Regex("serie|series|tv|stagione|episodio", RegexOption.IGNORE_CASE)
                    .containsMatchIn(href + " " + title)
                if (isTv) TvShow(id = href, title = title) else Movie(id = href, title = title)
            }
    }

    override suspend fun getHome(): List<Category> {
        val items = parseItems(service.page(pageUrl(1))).take(30)
        return if (items.isEmpty()) emptyList() else listOf(Category(name = "CineSearch · " + engineId, list = items))
    }

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (query.isBlank()) return if (page == 1) getHome().flatMap { it.list } else emptyList()
        return parseItems(service.page(pageUrl(page, query)))
    }

    override suspend fun getMovies(page: Int): List<Movie> = search("", page).filterIsInstance<Movie>()
    override suspend fun getTvShows(page: Int): List<TvShow> =
        if (moviesOnly) emptyList() else search("", page).filterIsInstance<TvShow>()

    private suspend fun details(id: String): Document = service.page(absolute(id))

    override suspend fun getMovie(id: String): Movie {
        val doc = details(id)
        val title = doc.selectFirst("h1, .entry-title, .post-title")?.text()?.trim().orEmpty()
        val poster = doc.selectFirst("meta[property=og:image], .post-thumbnail img, article img")?.let {
            absolute(it.attr("content").ifBlank { it.attr("src") })
        }.orEmpty()
        return Movie(id = id, title = title.ifBlank { engineId }, poster = poster)
    }

    override suspend fun getTvShow(id: String): TvShow {
        val doc = details(id)
        val title = doc.selectFirst("h1, .entry-title, .post-title")?.text()?.trim().orEmpty()
        return TvShow(id = id, title = title.ifBlank { engineId })
    }

    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = emptyList()
    override suspend fun getGenre(id: String, page: Int): Genre =
        Genre(id = id, name = engineId, shows = search(id, page).filterIsInstance<com.streamflixreborn.streamflix.models.Show>())
    override suspend fun getPeople(id: String, page: Int): People =
        People(id = id, name = engineId, filmography = emptyList())

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val doc = details(id)
        val urls = linkedSetOf<String>()
        doc.select("iframe[data-src], iframe[src], video source[src], a[href]").forEach { el: Element ->
            val raw = el.attr("data-src").ifBlank { el.attr("src") }.ifBlank { el.attr("href") }
            val url = absolute(raw)
            if (url.isNotBlank() && (el.tagName() == "iframe" || url.contains("embed", true) || url.contains("player", true))) {
                urls.add(url)
            }
        }
        return urls.mapIndexed { index, url ->
            Video.Server(id = url, name = engineId + " · Server " + (index + 1), src = url)
        }
    }

    override suspend fun getVideo(server: Video.Server): Video = Extractor.extract(server.src, server)
}

object CineSearchProviderCatalog {
    val providers: List<CineSearchNativeProvider> = listOf(
        CineSearchNativeProvider("CineSearch · CB01", "https://cb01one.live"),
        CineSearchNativeProvider("CineSearch · StreamingCommunity", "https://streamingunity.day"),
        CineSearchNativeProvider("CineSearch · GuardaSerie", "https://guardoseries.autos"),
        CineSearchNativeProvider("CineSearch · CBUno", "https://cb01vero.online", logoPath = "/templates/CINEBLOG01/img/favicon.ico"),
        CineSearchNativeProvider("CineSearch · Altadefinizione", "https://altadefinizioned.beer"),
        CineSearchNativeProvider("CineSearch · Altadefinizione01", "https://altadefinizione-01.tech"),
        CineSearchNativeProvider("CineSearch · Eurostreaming", "https://eurostreaming.host"),
        CineSearchNativeProvider("CineSearch · AnimeWorld", "https://www.animeworld.ac"),
        CineSearchNativeProvider("CineSearch · AnimeUnity", "https://animeunity.cv"),
        CineSearchNativeProvider("CineSearch · AnimeSaturn", "https://www.animesaturn.net"),
        CineSearchNativeProvider("CineSearch · GuardaFlix", "https://guardaplay.autos"),
        CineSearchNativeProvider("CineSearch · Filmez", "https://filmez.club", logoPath = "/wp-content/uploads/2022/11/favicon_filmez.jpg"),
        CineSearchNativeProvider("CineSearch · AnimeAV1", "https://animeav1.com"),
        CineSearchNativeProvider("CineSearch · AnimeNinja", "https://www.veranime.ninja"),
        CineSearchNativeProvider("CineSearch · FrenchAnime", "https://french-anime.com"),
        CineSearchNativeProvider("CineSearch · FrenchManga", "https://w16.french-manga.net"),
        CineSearchNativeProvider("CineSearch · AniWorld", "https://aniworld.to"),
        CineSearchNativeProvider("CineSearch · AniKoto", "https://anikototv.bz"),
        CineSearchNativeProvider("CineSearch · ToonItalia", "https://toonitalia.xyz"),
        CineSearchNativeProvider("CineSearch · FrembedS6", "https://frembed.blog"),
    )
}
