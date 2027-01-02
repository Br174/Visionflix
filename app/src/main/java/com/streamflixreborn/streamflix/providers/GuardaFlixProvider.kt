package com.streamflixreborn.streamflix.providers

import com.tanasi.retrofit_jsoup.converter.JsoupConverterFactory
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.Show
import com.streamflixreborn.streamflix.utils.TmdbUtils
import com.streamflixreborn.streamflix.extractors.Extractor
import com.streamflixreborn.streamflix.utils.DnsResolver
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import kotlinx.coroutines.*
import com.streamflixreborn.streamflix.models.Season
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Url
import retrofit2.http.Headers
import retrofit2.http.Query
import retrofit2.http.Path
import java.util.concurrent.TimeUnit
import java.net.URLEncoder
import java.util.Base64

object GuardaFlixProvider : EndpointManagedProvider {

    override val name: String = "GuardaFlix"
    override val builtInBaseUrl: String = Lab204Guarda.root
    override val baseUrl: String get() = ProviderEndpointRegistry.effectiveBaseUrl(name, builtInBaseUrl)
    override val logo: String get() = if (Lab204Guarda.modern(baseUrl)) "$baseUrl/favicon.ico" else "$baseUrl/wp-content/uploads/2021/05/cropped-Guarda-Flix-2.png"
    override val language: String = "it"

    private const val USER_AGENT = "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private interface GuardaFlixService {
        companion object {
            fun build(baseUrl: String): GuardaFlixService {
                val clientBuilder = OkHttpClient.Builder()
                    .readTimeout(30, TimeUnit.SECONDS)
                    .connectTimeout(30, TimeUnit.SECONDS)

                return Retrofit.Builder()
                    .baseUrl(baseUrl)
                    .addConverterFactory(JsoupConverterFactory.create())
                    .client(clientBuilder.dns(DnsResolver.doh).build())
                    .build()
                    .create(GuardaFlixService::class.java)
            }
        }

        @Headers(USER_AGENT)
        @GET(".")
        suspend fun getHome(): Document

        @Headers(USER_AGENT)
        @GET
        suspend fun getPage(@Url url: String): Document

        @Headers(USER_AGENT)
        @GET(".")
        suspend fun search(@Query(value = "s", encoded = true) query: String): Document

        @Headers(USER_AGENT)
        @GET("page/{page}/")
        suspend fun search(@Path("page") page: Int, @Query(value = "s", encoded = true) query: String): Document

        @Headers(USER_AGENT)
        @GET("page/{page}/")
        suspend fun movies(@Path("page") page: Int): Document
    }

    private var serviceUrl: String? = null
    private var serviceCache: GuardaFlixService? = null
    private val service: GuardaFlixService
        get() {
            val currentUrl = baseUrl
            if (serviceCache == null || serviceUrl != currentUrl) {
                serviceUrl = currentUrl
                serviceCache = GuardaFlixService.build(currentUrl)
            }
            return serviceCache!!
        }

    override fun onEndpointSelectionChanged() {
        cache.clear()
        titlePages.clear()
        filmCards.clear()
        serviceUrl = null
        serviceCache = null
    }

    private fun normalizeUrl(url: String): String {
        return when {
            url.startsWith("http") -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> baseUrl.trimEnd('/') + url
            url.isBlank() -> ""
            else -> baseUrl.trimEnd('/') + "/" + url.trimStart('/')
        }
    }

    private val sections = linkedMapOf("films" to "Film","series" to "Serie TV","nuove-uscite" to "Nuove uscite","brividi-e-suspense" to "Brividi e suspense")
    private val cache = java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<Show>>>()
    private suspend fun catalogue(path:String,page:Int):List<Show> {
        val root = baseUrl
        val link = Lab204Guarda.listing(root,path,page)
        cache[link]?.takeIf { System.currentTimeMillis()-it.first in 0L..600000L }?.let { return it.second }
        val doc = service.getPage(link)
        if(!Lab204Guarda.pageMatches(doc,page)) return emptyList()
        val cards = Lab204Guarda.cards(doc,root).also { filmCards.remember(it) }
        if(cache.size>240) cache.clear()
        if(cards.isNotEmpty()) cache[link] = System.currentTimeMillis() to cards
        return cards
    }
    private suspend fun section(path:String,page:Int) = try { catalogue(path,page) }
        catch (e:CancellationException) { throw e }
        catch (e:Exception) { if(Lab204Catalog.is451(e)) throw e else emptyList() }

    override suspend fun getHome(): List<Category> {
        if(Lab204Guarda.modern(baseUrl)) return coroutineScope {
            sections.map { (path,label) -> async {
                section(path,1).takeIf { it.isNotEmpty() }?.let { Category(label,it) }
            } }.awaitAll().filterNotNull().ifEmpty {
                val rows = Lab204Guarda.cards(service.getHome(),baseUrl).also { filmCards.remember(it) }
                if(rows.isEmpty()) error("GuardaFlix · Catalogo non disponibile")
                listOf(Category("GuardaFlix",rows))
            }
        }
        val doc = service.getHome()
        val categories = mutableListOf<Category>()

        doc.select("section.section.movies").forEach { section: Element ->
            val title = section.selectFirst("header .section-title")?.text()?.trim() ?: return@forEach
            val items = section.select(".post-lst li").mapNotNull { el: Element -> parseGridItem(el) }
            if (items.isNotEmpty()) {
                categories.add(Category(name = title, list = items))
            }
        }

        if (categories.isEmpty()) {
            val root = baseUrl
            val films = Lab204Catalog.films(doc,root).ifEmpty {
                Lab195ScrollArchive.snapshot(root) { html -> Lab204Catalog.films(org.jsoup.Jsoup.parse(html,root),root) }
            }
            if (films.isNotEmpty()) categories.add(Category("Film",films))
        }
        return categories
    }

    private fun parseGridItem(el: Element): AppAdapter.Item? {
        val title = el.selectFirst(".entry-title")?.text()?.trim() ?: return null
        val href = Lab201Playback.url(baseUrl,el.selectFirst("a.lnk-blk")?.attr("href") ?: return null) ?: return null
        if (!AdaptiveSourceRules.matchesSameHost(baseUrl,href)) return null
        val poster = el.selectFirst("img")?.attr("src")?.let { normalizeUrl(it) } ?: ""
        val rating = el.selectFirst(".vote")?.text()?.trim()?.toDoubleOrNull()

        return Movie(
            id = href,
            title = title,
            poster = poster,
            rating = rating
        ).also { filmCards.remember(listOf(it)) }
    }

    // The title grid already consumes films and series page by page.
    internal fun usesPagedSections() = Lab204Guarda.modern(baseUrl)

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if(Lab204Guarda.modern(baseUrl)) {
            if(query.isBlank()) return if(page>1) emptyList() else sections.map { Genre(id="$baseUrl/"+it.key,name=it.value) }
            val needle=Lab204Guarda.key(query)
            if(needle.isBlank()) return emptyList()
            val seen=hashSetOf<String>()
            val results=mutableListOf<AppAdapter.Item>()
            var pending=listOf("films","series")
            var n=1
            val offset=(page-1).coerceAtLeast(0)*30
            while(pending.isNotEmpty() && results.size<offset+30) {
                val batch=coroutineScope { pending.map { path -> async { path to section(path,n) } }.awaitAll() }
                pending=batch.filter { it.second.isNotEmpty() }.map { it.first }
                var fresh=false
                for ((_,items) in batch) for (item in items) {
                    val id=if(item is Movie) item.id else (item as TvShow).id
                    if(!seen.add(id)) continue
                    fresh=true
                    val key=Lab204Guarda.key((if(item is Movie) item.title else (item as TvShow).title).orEmpty())
                    if(key.contains(needle)) results.add(item)
                }
                if(!fresh || (page==1 && results.any {
                    Lab204Guarda.key((if(it is Movie) it.title else (it as TvShow).title).orEmpty()) == needle
                })) break
                n++
            }
            return results.drop(offset).take(30)
        }
        if (query.isBlank()) {
            if (page > 1) return emptyList()
            val doc = service.getHome()
            val links = doc.select("li.menu-item:has(> a[href*='/movies']) ul.sub-menu li a[href]")
            return links.mapNotNull { a: Element ->
                val href = a.attr("href").trim()
                val text = a.text().trim()
                if (href.isBlank() || text.isBlank()) return@mapNotNull null
                Genre(id = href, name = text)
            }
        }

        val encoded = URLEncoder.encode(query, "UTF-8")
        if (page > 1) {
            val firstDoc = service.search(encoded)
            val hasPager = firstDoc.selectFirst(".navigation.pagination .nav-links a.page-link") != null
            if (!hasPager) return emptyList()
        }

        val doc = if (page > 1) service.search(page, encoded) else service.search(encoded)

        return doc.select(".post-lst li").mapNotNull { el: Element -> parseGridItem(el) }.ifEmpty { Lab204Catalog.films(doc,baseUrl) }
    }

    override suspend fun getMovies(page: Int): List<Movie> {
        if(Lab204Guarda.modern(baseUrl)) return catalogue("films",page).filterIsInstance<Movie>()
        val doc = if (page > 1) service.movies(page) else service.getHome()
        
        return doc.select("section.section.movies .post-lst li").mapNotNull { el: Element ->
            parseGridItem(el) as? Movie
        }.ifEmpty { Lab204Catalog.films(doc,baseUrl) }
    }

    override suspend fun getTvShows(page: Int): List<TvShow> {
        if(Lab204Guarda.modern(baseUrl)) return catalogue("series",page).filterIsInstance<TvShow>()
        return emptyList() // GuardaFlix is movies only
    }

    private val filmCards = GuardaFilmCards()
    private val titlePages = GuardaTitlePages()
    private suspend fun titleDocument(page: String): Document =
        titlePages.load(page) { service.getPage(page) }

    override suspend fun getMovie(id: String): Movie =
        filmCards.detail(id) { loadFilm(id) }

    private suspend fun loadFilm(id: String): Movie {
        if(Lab204Guarda.modern(baseUrl)) {
            val detail=titleDocument(Lab201Playback.page(baseUrl,id,name))
            return Movie(id=id,title=detail.selectFirst("h1")?.text().orEmpty(),poster=Lab204Guarda.poster(detail),
                overview=detail.selectFirst("meta[name=description]")?.attr("content"),providerName=name)
        }
        val doc = titleDocument(Lab201Playback.page(baseUrl,id,name))
        
        val title = doc.selectFirst("h1.entry-title")?.text()?.trim() ?: ""
        
        val tmdbMovie = try { TmdbUtils.getMovie(title, language = language) }
        catch (e: retrofit2.HttpException) { if (e.code() == 500) null else throw e }

        val poster = tmdbMovie?.poster ?: doc.selectFirst(".post-thumbnail img")?.attr("src")?.let { normalizeUrl(it) } ?: ""
        val description = tmdbMovie?.overview ?: doc.selectFirst(".description p")?.text()?.trim() ?: ""
        val rating = tmdbMovie?.rating ?: doc.selectFirst("span.vote.fa-star .num")?.text()?.trim()
            ?.replace(',', '.')
            ?.toDoubleOrNull()

        val runtime = doc.selectFirst("span.duration.fa-clock.far")?.text()?.trim()?.let { text ->
            val hours = Regex("(\\d+)h").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val minutes = Regex("(\\d+)m").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            if (hours > 0 || minutes > 0) hours * 60 + minutes else null
        }

        val genres = tmdbMovie?.genres ?: doc.select("span.genres a[href]").map { a: Element ->
            Genre(
                id = a.attr("href"),
                name = a.text().trim()
            )
        }

        val cast = doc.select("ul.cast-lst p a[href]").map { a: Element ->
            val name = a.text().trim()
            val tmdbPerson = tmdbMovie?.cast?.find { it.name.equals(name, ignoreCase = true) }
            People(
                id = a.attr("href").trim(),
                name = name,
                image = tmdbPerson?.image
            )
        }

        // Trailer: extract from inlined base64 script (funciones_public_js-js-extra)
        val trailer: String? = tmdbMovie?.trailer ?: runCatching {
            val b64Src = doc.selectFirst("script#funciones_public_js-js-extra[src^=data:text/javascript;base64,]")
                ?.attr("src")
                ?.substringAfter("base64,")
                ?: ""
            if (b64Src.isBlank()) null else {
                val decoded = String(Base64.getDecoder().decode(b64Src))
                val fromTrailer = Regex("""\"trailer\"\s*:\s*\".*?src=\\\"(https?:\\/\\/www\.youtube\.com\\/embed\\/[^\\\"]+)\\\"""")
                    .find(decoded)
                    ?.groupValues?.getOrNull(1)
                fromTrailer
                    ?.replace("\\/", "/")
                    ?.let { mapTrailerToWatchUrl(it) }
            }
        }.getOrNull()

        return Movie(
            id = id,
            title = title,
            poster = poster,
            overview = description,
            rating = rating,
            released = tmdbMovie?.released?.let { "${it.get(java.util.Calendar.YEAR)}" },
            genres = genres,
            cast = cast,
            trailer = trailer,
            banner = tmdbMovie?.banner,
            runtime = tmdbMovie?.runtime ?: runtime,
            imdbId = tmdbMovie?.imdbId
        )
    }

    private fun mapTrailerToWatchUrl(url: String): String {
        return when {
            url.contains("youtube.com/embed/") -> url
                .replace("/embed/", "/watch?v=")
                .substringBefore("?")
            else -> url
        }
    }

    override suspend fun getTvShow(id: String): TvShow {
        if(Lab204Guarda.modern(baseUrl)) {
            val detail=titleDocument(Lab201Playback.page(baseUrl,id,name))
            return TvShow(id=id,title=detail.selectFirst("h1")?.text().orEmpty(),poster=Lab204Guarda.poster(detail),
                seasons=Lab204Guarda.counts(detail).keys.sorted().map { Season(id="$id#s$it",number=it) })
        }
        throw Exception("TV shows not supported")
    }

    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        if(Lab204Guarda.modern(baseUrl)) {
            val number=seasonId.substringAfterLast("#s").toInt()
            val detail=service.getPage(Lab201Playback.page(baseUrl,seasonId,name))
            val count=Lab204Guarda.counts(detail)[number] ?: return emptyList()
            return (1..count).map { Episode(id=seasonId+"e"+it,number=it,title="Episodio $it") }
        }
        throw Exception("TV shows not supported")
    }

    override suspend fun getGenre(id: String, page: Int): Genre {
        if(Lab204Guarda.modern(baseUrl)) {
            val path=id.substringAfterLast('/')
            return Genre(id=id,name=sections.getValue(path),shows=catalogue(path,page))
        }
        val base = if (id.startsWith("http")) id.removeSuffix("/") else "$baseUrl/${id.removePrefix("/").removeSuffix("/")}"
        if (page > 1) {
            // Check if the category has pagination on the first page
            val firstDoc = service.getPage("$base/")
            val name = firstDoc.selectFirst(".section-header .section-title, h1.section-title, h1")?.text()?.trim() ?: ""
            val hasPager = firstDoc.selectFirst(".navigation.pagination .nav-links a.page-link") != null
            if (!hasPager) {
                return Genre(id = id, name = name, shows = emptyList())
            }
            val doc = service.getPage("$base/page/$page/")
        val shows: List<Show> = doc.select("ul.post-lst li").mapNotNull { li: Element -> parseGridItem(li) as? Show }
            return Genre(id = id, name = name, shows = shows)
        } else {
            val doc = service.getPage("$base/")
            val name = doc.selectFirst(".section-header .section-title, h1.section-title, h1")?.text()?.trim() ?: ""
            val shows: List<Show> = doc.select("ul.post-lst li").mapNotNull { li: Element -> parseGridItem(li) as? Show }
            return Genre(id = id, name = name, shows = shows)
        }
    }

    override suspend fun getPeople(id: String, page: Int): People {
        val doc = service.getPage(id)

        val name = doc.selectFirst(".section-header .section-title, h1.section-title, h1")?.text()?.trim()
            ?: ""

        if (page > 1) {
            return People(
                id = id,
                name = name,
                filmography = emptyList()
            )
        }

        val filmography = doc.select("ul.post-lst li").mapNotNull { li: Element ->
            parseGridItem(li) as? Show
        }

        return People(
            id = id,
            name = name,
            filmography = filmography
        )
    }

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        val page = Lab201Playback.page(baseUrl,id,name)
        val doc = titleDocument(page)
        if(Lab204Guarda.modern(baseUrl) || Lab204Guarda.titlePage(doc.location()) != null) {
            fun players(d:Document):List<Video.Server> =
                if(videoType is Video.Type.Episode)
                    (Lab201Playback.episode(d,page,videoType.season.number,videoType.number) +
                        Lab203Player.episode(d,page,videoType.season.number,videoType.number)).distinctBy { it.src }
                else (Lab204Guarda.media(d,page) + Lab201Playback.links(d,page)).distinctBy { it.src }
            return players(doc).ifEmpty { Lab195ScrollArchive.snapshot(page) { players(org.jsoup.Jsoup.parse(it,page)) } }
        }
        val outer = Lab201Playback.links(doc,doc.location().ifBlank { page })
        if (outer.any { Lab201Playback.direct(it.src) }) return outer
        val nested = mutableListOf<Video.Server>()
        for (frame in outer.filterNot { Lab201Playback.direct(it.src) }.take(4)) {
            try {
                kotlinx.coroutines.withTimeoutOrNull(4000L) {
                    val embed = service.getPage(frame.src)
                    nested.addAll(Lab201Playback.links(embed,embed.location().ifBlank { frame.src }))
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { /* The outer frame can itself be playable. */ }
        }
        return (nested + outer).distinctBy { it.src }.sortedByDescending { Lab201Playback.direct(it.src) }
    }

    override suspend fun getVideo(server: Video.Server): Video {
        return Lab201Playback.video(server)
    }
}

internal class GuardaTitlePages(private val now: () -> Long = { System.nanoTime() / 1000000L }) {
    private data class Entry(val url: String, val at: Long, val doc: Document)
    @Volatile private var last: Entry? = null
    fun clear() { last = null }

    suspend fun load(url: String, fetch: suspend () -> Document): Document {
        last?.takeIf { it.url == url && now() - it.at in 0L until 30000L }
            ?.let { return it.doc.clone() }
        val doc = try {
            fetch()
        } catch (e: retrofit2.HttpException) {
            if (e.code() != 500) throw e
            kotlinx.coroutines.delay(600L)
            try {
                fetch()
            } catch (again: retrofit2.HttpException) {
                if (again.code() != 500) throw again
                throw java.io.IOException("GuardaFlix · Pagina del titolo non disponibile dopo due tentativi (HTTP 500). Riprova tra poco.", again)
            }
        }
        if (doc.selectFirst("h1, video, iframe, source") != null)
            last = Entry(url, now(), doc.clone())
        return doc
    }
}

internal class GuardaFilmCards {
    private val films = LinkedHashMap<String, Movie>()
    @Synchronized fun clear() = films.clear()
    @Synchronized fun remember(rows: List<Show>) {
        for (film in rows.filterIsInstance<Movie>()) {
            if (film.title.isBlank()) continue
            films.remove(film.id)
            films[film.id] = film.copy()
            if (films.size > 2000) films.remove(films.keys.first())
        }
    }

    suspend fun detail(id: String, load: suspend () -> Movie): Movie {
        return try { load() } catch (e: java.io.IOException) {
            if ((e.cause as? retrofit2.HttpException)?.code() != 500) throw e
            synchronized(this) { films[id]?.copy()?.apply { providerName = "GuardaFlix" } } ?: throw e
        }
    }
}
