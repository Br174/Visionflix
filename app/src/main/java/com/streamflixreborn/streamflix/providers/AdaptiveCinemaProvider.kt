package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.BuildConfig
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.SourcePreferences
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * An isolated, conservative adapter for publicly accessible HTML catalogues.
 * Known providers keep their specialized engines; this provider is for unknown
 * source domains that expose ordinary search pages and HTML5 video sources.
 * No browser emulation, protected-session replay, DRM or anti-bot bypass.
 */
object AdaptiveCinemaProvider : EndpointManagedProvider {
    override val name = "Adaptive Cinema"
    override val language = "it"
    override val builtInBaseUrl = SourcePreferences.DEFAULT_WEB_SOURCE
    override val baseUrl: String
        get() = ProviderEndpointRegistry.effectiveBaseUrl(name, builtInBaseUrl)
    // Local, independent logo: never confuse Adaptive Cinema with TMDb.
    override val logo: String = "android.resource://${BuildConfig.APPLICATION_ID}/drawable/ic_adaptive_cinema_logo"

    private const val FETCH_TIMEOUT = 5_000
    private const val UA = "Mozilla/5.0 (Android; Verlezza Vision) AppleWebKit/537.36"

    private fun publicUrl(raw: String): Boolean = AdaptiveSourceRules.isPublicHttpUrl(raw)


    private val verified = java.util.concurrent.ConcurrentHashMap<String,Long>()
    internal fun ready(url: String) = (verified[url.trimEnd('/')] ?: 0L) > System.currentTimeMillis()
    internal fun available() = verified.values.any { it > System.currentTimeMillis() }
    internal fun manualReady() = ProviderEndpointRegistry.manualEndpoint(name)?.let { ready(it) } == true

    private suspend fun activeSites(): List<String> {
        val selected = ProviderEndpointRegistry.diagnosticAddress(name) ?: ProviderEndpointRegistry.selectedOverride(name)
        if (selected != null) return if (publicUrl(selected) && (ready(selected) || recognizesSite(selected))) listOf(selected) else emptyList()
        val manual = ProviderEndpointRegistry.manualEndpoint(name)
        if (manual != null) return if (ready(manual) || recognizesSite(manual)) listOf(manual) else emptyList()
        val entries = ProviderEndpointRegistry.refreshIfNeeded(Provider.providers.keys)
        return entries.asSequence()
            .filter { it.engineName == name && it.healthy && ready(it.url) }
            .map { it.url }
            .filter(::publicUrl)
            .distinct()
            .take(1)
            .toList()
    }

    private suspend fun page(url: String): Document? = withContext(Dispatchers.IO) {
        if (!publicUrl(url)) return@withContext null
        withTimeoutOrNull(FETCH_TIMEOUT.toLong() + 1_000L) {
            runCatching {
                Jsoup.connect(url).userAgent(UA).timeout(FETCH_TIMEOUT)
                    .followRedirects(false).maxBodySize(512 * 1024).get()
            }.getOrNull()?.takeIf { publicUrl(it.location()) }
        }
    }

    private fun cards(doc: Document): List<Movie> {
        val elements = doc.select("article:has(h2 a[href]), article:has(h3 a[href]), .post:has(h2 a[href]), .movie:has(a[href]), .film:has(a[href])")
        return elements.mapNotNull { element ->
            val a = element.selectFirst("h2 a[href], h3 a[href], a[title][href], a[href]") ?: return@mapNotNull null
            val title = a.attr("title").ifBlank { a.text() }.trim()
            val url = a.absUrl("href")
            if (title.length !in 3..140 || !publicUrl(url)) return@mapNotNull null
            if (!AdaptiveSourceRules.matchesSameHost(doc.location(), url)) return@mapNotNull null
            val poster = element.selectFirst("img")?.let { img ->
                img.absUrl("data-src").ifBlank { img.absUrl("src") }
            }
            Movie(id = url, title = title, poster = poster, providerName = name, providerEndpoint = java.net.URI(doc.location()).resolve("/").toString().trimEnd('/'))
        }.distinctBy { it.id }
    }

    /** A homepage returning HTTP 200 is not enough: require a usable media catalogue. */
    suspend fun recognizesSite(site: String): Boolean {
        if (Lab200Sources.nonHtml(site)) return false
        val key = site.trimEnd('/')
        val good = withTimeoutOrNull(12000L) {
            val doc = page(site) ?: return@withTimeoutOrNull false
            val items = cards(doc)
            if (items.size < 2) return@withTimeoutOrNull false
            items.take(3).any { movie ->
                val detail = page(movie.id) ?: return@any false
                AdaptiveMediaLinks.fromDocument(detail).any check@{ link ->
                    try {
                        val video = if (link.kind == AdaptiveMediaLinks.Kind.DIRECT) Video(source=link.url)
                            else Extractor.extract(link.url,Video.Server(link.url,"Player",link.url))
                        withContext(Dispatchers.IO) { Lab200Sources.media(video) }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                      catch (_: Exception) { false }
                }
            }
        } == true
        if (good) verified[key] = System.currentTimeMillis()+660000L else verified.remove(key)
        return good
    }

    private val nextPages = java.util.concurrent.ConcurrentHashMap<String, String>()

    private suspend fun scan(site: String, query: String?, pageNumber: Int): List<Movie> {
        val scope = site + "|" + query.orEmpty() + "|"
        val candidate = nextPages[scope + pageNumber] ?: if (query.isNullOrBlank()) {
            if (pageNumber > 1) site.trimEnd('/') + "/page/$pageNumber/" else site
        } else {
            val term = URLEncoder.encode(query, "UTF-8")
            val suffix = if (pageNumber > 1) "/page/$pageNumber/" else "/"
            site.trimEnd('/') + suffix + "?s=$term"
        }
        val doc = page(candidate) ?: return emptyList()
        val next = doc.selectFirst("a[rel=next], a.next[href], .next a[href], a.nextpostslink[href]")
            ?.absUrl("href")
        if (next != null && next != candidate && AdaptiveSourceRules.matchesSameHost(site, next)) {
            if (nextPages.size > 256) nextPages.clear()
            nextPages[scope + (pageNumber + 1)] = next
        }
        return cards(doc)
    }

    private suspend fun collect(query: String?, pageNumber: Int): List<Movie> = coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        activeSites().map { site ->
            async(Dispatchers.IO) { gate.withPermit { scan(site, query, pageNumber) } }
        }.awaitAll().flatten().distinctBy { it.id }
    }

    override suspend fun getHome(): List<Category> {
        val films = getMovies()
        return if (films.isEmpty()) emptyList() else listOf(Category("Film da sorgenti web compatibili", films))
    }

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (query.isBlank()) return getMovies(page)
        return collect(query, page)
    }

    override suspend fun getMovies(page: Int): List<Movie> = collect(null, page)
    override suspend fun getTvShows(page: Int): List<TvShow> = emptyList()
    override suspend fun getMovie(id: String): Movie {
        val doc = page(id) ?: throw IllegalArgumentException("Pagina non accessibile")
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.takeIf { it.isNotBlank() } ?: doc.title()
        val poster = doc.selectFirst("meta[property=og:image]")?.absUrl("content")
        return Movie(id = id, title = title, poster = poster, providerName = name, providerEndpoint = id)
    }
    override suspend fun getTvShow(id: String): TvShow = throw UnsupportedOperationException("Catalogo serie non riconosciuto")
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> = emptyList()
    override suspend fun getGenre(id: String, page: Int): Genre = Genre(id, "")
    override suspend fun getPeople(id: String, page: Int): People = People(id, "")

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        if (activeSites().none { AdaptiveSourceRules.matchesSameHost(it,id) }) return emptyList()
        val doc = page(id) ?: return emptyList()
        return AdaptiveMediaLinks.fromDocument(doc).mapIndexed { index, link ->
            Video.Server(
                id = "adaptive-${link.kind.name.lowercase()}:${link.url}",
                name = if (link.kind == AdaptiveMediaLinks.Kind.DIRECT) "Diretto ${index + 1}" else "Player incorporato ${index + 1}",
                src = link.url,
            )
        }
    }

    override suspend fun getVideo(server: Video.Server): Video {
        val source = server.src.ifBlank { server.id }
        require(publicUrl(source)) { "Flusso non accessibile" }
        if (server.id.startsWith("adaptive-embed:")) {
            // Reuse existing specialized extractors only for a public embedded player.
            // Never treat an iframe webpage as a playable media stream.
            val video = Extractor.extract(source, server)
            require(publicUrl(video.source)) { "Nessun flusso pubblico valido dal player incorporato" }
            return video
        }
        return Video(source = source)
    }
}
