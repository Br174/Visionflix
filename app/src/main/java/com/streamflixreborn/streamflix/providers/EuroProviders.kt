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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document


import com.streamflixreborn.streamflix.models.Season
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI

internal object EuroPages {
    data class Card(val url: String, val title: String, val image: String?, val movie: Boolean)
    data class Row(val season: Int, val episode: Int, val title: String, val links: MutableMap<String,String> = linkedMapOf())

    fun address(root: String, archive: Boolean, film: Boolean, page: Int, query: String = ""): String {
        require(page > 0)
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val prefix = root.trimEnd('/')
        if (archive) {
            val path = if (q.isEmpty()) "archive?type=" + (if (film) "film" else "tv") else "search?q=$q"
            return "$prefix/$path" + if (page == 1) "" else "&page=$page"
        }
        return prefix + (if (page == 1) "/" else "/page/$page/") + if (q.isEmpty()) "" else "?s=$q"
    }

    fun seriesArchive(root: String, page: Int): String {
        require(page > 0)
        return root.trimEnd('/') + "/category/serie-tv-archive/" + if (page == 1) "" else "page/$page/"
    }

    fun redirect(from: String, location: String?, seen: Set<String>): String? {
        if (location.isNullOrBlank()) return null
        val next = runCatching { URI(from).resolve(location).toString().substringBefore('#') }.getOrNull() ?: return null
        if (!AdaptiveSourceRules.matchesSameHost(from,next) || next in seen) return null
        if (URI(from).scheme == "https" && URI(next).scheme != "https") return null
        return next
    }

    fun cards(doc: Document, archive: Boolean): List<Card> {
        val selector = if (!archive && doc.selectFirst("li.post h2 a[href]") != null) "li.post h2 a[href]" else if (archive) "a[href*=/detail/]" else "h2 a[href], h3 a[href], a[href]:has(h2), article a[href]:has(img)"
        return doc.select(selector).mapNotNull { a ->
            val url = a.absUrl("href").substringBefore('#')
            if (!AdaptiveSourceRules.matchesSameHost(doc.location(),url)) return@mapNotNull null
            val path = (runCatching { URI(url).path }.getOrNull() ?: return@mapNotNull null).trim('/')
            if (archive && !Regex("detail/(film|tv)-[0-9]+.*").matches(path)) return@mapNotNull null
            if (!archive && (path.isBlank() || '/' in path || path in setOf("contatti","dmca","disclaimer","sitemap"))) return@mapNotNull null
            if (a.closest("aside,footer,nav,.sidebar") != null) return@mapNotNull null
            val img = a.selectFirst("img") ?: a.closest("article,li,.item,.post")?.selectFirst("img")
            val title = a.selectFirst("h2,h3,.title")?.text().orEmpty().ifBlank { a.attr("title") }
                .ifBlank { img?.attr("alt").orEmpty() }.ifBlank { a.text() }.removeSuffix(" streaming").trim()
            if (title.isBlank()) return@mapNotNull null
            Card(url,title,img?.let { it.absUrl("data-src").ifBlank { it.absUrl("data-lazy-src") }.ifBlank { it.absUrl("data-original") }.ifBlank { it.absUrl("src") } },path.startsWith("detail/film-"))
        }.distinctBy { it.url }
    }

    fun rows(doc: Document): List<Row> {
        val pattern = Regex("""(?i)(?<!\d)s?(\d{1,2})\s*[xe×]\s*(\d{1,3})(?!\d)""")
        val rows = linkedMapOf<Pair<Int,Int>, Row>()
        var current: Row? = null
        val line = StringBuilder()
        fun flush() {
            val raw = line.toString()
            line.clear()
            val m = pattern.findAll(raw).lastOrNull()
            if (m != null) {
                val key = m.groupValues[1].toInt() to m.groupValues[2].toInt()
                val title = raw.substring(m.range.last+1).trim(' ','–','-','—',':')
                current = rows.getOrPut(key) { Row(key.first,key.second,title) }
            } else if (raw.isNotBlank() && raw.any { it.isLetter() }) current = null
        }
        fun visit(node: Node) {
            when {
                node is TextNode -> line.append(node.text())
                node is Element && node.tagName() in setOf("script","style","footer","aside","nav") -> return
                node is Element && node.tagName()=="a" -> {
                    flush()
                    val link = node.absUrl("href")
                    if (AdaptiveSourceRules.isPublicHttpUrl(link) && !AdaptiveSourceRules.matchesSameHost(doc.location(),link))
                        current?.links?.put(link,node.text().ifBlank { URI(link).host })
                }
                else -> {
                    node.childNodes().forEach { visit(it) }
                    if (node is Element && node.tagName() in setOf("br","p","li","tr","div")) {
                        flush()
                        current = null
                    }
                }
            }
        }
        visit(doc.body())
        flush()
        doc.select("[data-season][data-episode]").forEach { el ->
            val s = el.attr("data-season").toIntOrNull() ?: return@forEach
            val e = el.attr("data-episode").toIntOrNull() ?: return@forEach
            val row = rows.getOrPut(s to e) { Row(s,e,el.text()) }
            Lab201Playback.links(el,doc.location()).forEach { row.links[it.src] = it.name }
            el.select("a[href],iframe[src]").forEach { item ->
                val url = item.absUrl(if (item.hasAttr("href")) "href" else "src")
                if (AdaptiveSourceRules.isPublicHttpUrl(url)) row.links[url] = item.text().ifBlank { URI(url).host }
            }
        }
        return rows.values.toList()
    }
}

internal object EuroSeriesProvider : EuroBase("Eurostreaming Serie", "https://eurostreamings.digital", false)
internal object EuroArchiveProvider : EuroBase("Eurostreaming Archivio", "https://eurostreaming.design", true)

internal abstract class EuroBase(
    override val name: String, override val builtInBaseUrl: String, private val archive: Boolean
) : EndpointManagedProvider {
    override val language = "it"
    override val baseUrl get() = ProviderEndpointRegistry.effectiveBaseUrl(name,builtInBaseUrl)
    override val logo get() = "$baseUrl/favicon.ico"

    private val http by lazy {
        okhttp3.OkHttpClient.Builder()
            .dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
            .followRedirects(false).followSslRedirects(false)
            .callTimeout(6,java.util.concurrent.TimeUnit.SECONDS).build()
    }

    private suspend fun read(url: String, root: String = baseUrl): Document = withContext(Dispatchers.IO) {
        require(AdaptiveSourceRules.matchesSameHost(root,url))
        val seen = linkedSetOf<String>()
        var current = url
        repeat(4) {
            seen.add(current)
            val request = okhttp3.Request.Builder().url(current)
                .header("User-Agent","Mozilla/5.0 (Android) VerlezzaVision/1.0")
                .header("Accept","text/html,application/xhtml+xml").build()
            http.newCall(request).execute().use { response ->
                if (response.isRedirect) {
                    current = EuroPages.redirect(current,response.header("Location"),seen)
                        ?: throw java.io.IOException("Reindirizzamento non valido per $name")
                } else {
                    if (!response.isSuccessful) throw java.io.IOException("$name HTTP "+response.code)
                    return@withContext Jsoup.parse(response.peekBody(3000000L).string(),current)
                }
            }
        }
        throw java.io.IOException("Troppi reindirizzamenti per $name")
    }

    internal open suspend fun availableAt(root: String): Boolean {
        return try { firstPage(root).isNotEmpty() }
        catch (_: java.io.IOException) { false }
    }

    private suspend fun showDocument(id: String): Document = read(detail(id))

    private fun detail(id: String): String {
        require(!id.startsWith("series:")) { "Scheda precedente da aggiornare" }
        val uri = URI(id.substringBefore('#'))
        require(!uri.isAbsolute || AdaptiveSourceRules.matchesSameHost(baseUrl,uri.toString()) || Lab194WebFeed.engine(uri.toString()) == name || (name == "Eurostreaming" && Lab194WebFeed.engine(uri.toString()) == "Eurostreaming Serie"))
        require(uri.rawPath.startsWith("/") && !uri.rawPath.startsWith("//"))
        return baseUrl.trimEnd('/') + uri.rawPath + (uri.rawQuery?.let { "?"+it } ?: "")
    }

    private val firstGate = kotlinx.coroutines.sync.Mutex()
    @Volatile private var last: Triple<String,Long,List<EuroPages.Card>>? = null
    private suspend fun firstPage(root: String): List<EuroPages.Card> = firstGate.withLock {
        val key = root.trimEnd('/')
        last?.takeIf { it.first == key && System.currentTimeMillis()-it.second in 0L..60000L }?.let { return@withLock it.third }
        val home = "$key/"
        val other = if (archive) "$key/archive" else EuroPages.seriesArchive(key,1)
        for (url in listOf(home,other)) {
            val cards = try { EuroPages.cards(read(url,key),archive) }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
            if (cards.isNotEmpty()) {
                last = Triple(key,System.currentTimeMillis(),cards)
                return@withLock cards
            }
        }
        val rendered = if (home.startsWith("https://")) Lab195ScrollArchive.snapshot(home) { html ->
            EuroPages.cards(Jsoup.parse(html,home),archive)
        } else emptyList()
        if (rendered.isNotEmpty()) last = Triple(key,System.currentTimeMillis(),rendered)
        rendered
    }

    private suspend fun list(page: Int, film: Boolean, q: String = ""): List<EuroPages.Card> {
        val url = EuroPages.address(baseUrl,archive,film,page,q)
        if (page == 1 && q.isBlank()) {
            val primary = firstPage(baseUrl)
            if (!archive && primary.isNotEmpty()) return primary
            if (archive) {
                val typed = try { EuroPages.cards(read(url),true) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { emptyList() }
                return (typed + primary).distinctBy { it.url }
            }
        }
        val doc = read(url)
        if (page > 1 && doc.selectFirst("link[rel=canonical]")?.absUrl("href") == EuroPages.address(baseUrl,archive,film,1,q)) return emptyList()
        return EuroPages.cards(doc,archive)
    }

    override suspend fun getMovies(page: Int): List<Movie> = if (!archive) emptyList() else
        list(page,true).filter { it.movie }.map { Movie(id=it.url,title=it.title,poster=it.image,providerName=name) }

    override fun onEndpointSelectionChanged() { last = null }

    private suspend fun shows(page: Int, query: String = ""): List<EuroPages.Card> =
        list(page,false,query)

    override suspend fun getTvShows(page: Int) = shows(page).filterNot { it.movie }
        .map { TvShow(id=it.url,title=it.title,poster=it.image,providerName=name) }

    override suspend fun getHome(): List<Category> = coroutineScope {
        val movies = async { try { getMovies(1) } catch (_: java.io.IOException) { emptyList() } }
        val series = try { getTvShows(1) } catch (_: java.io.IOException) { emptyList() }
        val films = movies.await()
        if (series.isEmpty() && films.isEmpty())
            throw java.io.IOException("$name non raggiungibile. Controlla l'indirizzo nelle impostazioni del provider.")
        buildList {
            if (series.isNotEmpty()) add(Category("Serie TV",series))
            if (films.isNotEmpty()) add(Category("Film",films))
        }
    }

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (query.isBlank()) return getTvShows(page) + (try { getMovies(page) } catch (_: java.io.IOException) { emptyList() })
        return shows(page,query).map { c ->
            if (c.movie) Movie(id=c.url,title=c.title,poster=c.image,providerName=name)
            else TvShow(id=c.url,title=c.title,poster=c.image,providerName=name)
        }
    }

    private fun title(doc: Document) = (doc.selectFirst("h1")?.text() ?: doc.title().substringBefore("|")).removeSuffix(" streaming").trim()
    private fun poster(doc: Document) = doc.selectFirst("meta[property=og:image]")?.absUrl("content") ?: doc.selectFirst("article img")?.absUrl("src")
    override suspend fun getMovie(id: String): Movie {
        require(archive)
        val doc = read(detail(id))
        return Movie(id=id,title=title(doc),poster=poster(doc),overview=doc.selectFirst("meta[name=description]")?.attr("content"),providerName=name)
    }
    override suspend fun getTvShow(id: String): TvShow {
        val doc = showDocument(id)
        val seasons = (EuroPages.rows(doc).map { it.season } + Lab203Player.groups(doc,baseUrl).keys).distinct().sorted().map { Season(id="$id#s$it",number=it) }
        return TvShow(id=id,title=title(doc),poster=poster(doc),overview=doc.selectFirst("meta[name=description]")?.attr("content"),providerName=name,seasons=seasons)
    }
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        val number = seasonId.substringAfterLast("#s").toInt()
        val doc = showDocument(seasonId)
        val embedded = Lab203Player.groups(doc,baseUrl)[number].orEmpty().map { Episode(id=seasonId+"e"+it,number=it,title="Episodio $it") }
        return (EuroPages.rows(doc).filter { it.season==number }.sortedBy { it.episode }.map {
            Episode(id=seasonId+"e"+it.episode,number=it.episode,title=it.title.ifBlank { "Episodio "+it.episode })
        } + embedded).distinctBy { it.number }.sortedBy { it.number }
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        if ('#' !in id && videoType !is Video.Type.Episode) {
            val url = detail(id)
            val native = runCatching { Lab201Playback.links(showDocument(id),url) }.getOrDefault(emptyList())
            return native
        }
        val key = if ('#' in id) id.substringAfterLast('#') else (videoType as Video.Type.Episode).let { "s"+it.season.number+"e"+it.number }
        val doc = showDocument(id)
        val row = EuroPages.rows(doc).firstOrNull { "s"+it.season+"e"+it.episode == key }
        val nested = if (videoType is Video.Type.Episode) Lab203Player.episode(doc,baseUrl,videoType.season.number,videoType.number) else emptyList()
        return (row?.links.orEmpty().map { (url,label) -> Video.Server(id=url,name=label,src=url) } + nested).distinctBy { it.src }
    }
    override suspend fun getVideo(server: Video.Server): Video {
        require(AdaptiveSourceRules.isPublicHttpUrl(server.src))
        return Lab201Playback.video(server)
    }
    override suspend fun getGenre(id: String,page: Int): Genre {
        if (id != "euro:archive") return Genre(id,"")
        val rows = if (archive) getTvShows(page) else EuroPages.cards(read(EuroPages.seriesArchive(baseUrl,page)),false).map { TvShow(id=it.url,title=it.title,poster=it.image,providerName=name) }
        return Genre(id,"Archivio serie TV",rows)
    }
    override suspend fun getPeople(id: String,page: Int) = People(id,"")
}

internal object EuroStreamingProvider : EuroBase("Eurostreaming","https://eurostreamings.digital",false) {
    override val baseUrl: String get() = ProviderEndpointRegistry.effectiveBaseUrl(name,EuroSeriesProvider.baseUrl)
    internal fun usesFilmArchive(id: String) = java.net.URI.create(id.substringBefore('#')).path.orEmpty().startsWith("/detail/")
    private suspend fun <T> safe(block: suspend () -> List<T>): List<T> = try {
        kotlinx.coroutines.withTimeoutOrNull(14500L) { block() }.orEmpty()
    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
      catch (_: Exception) { emptyList() }

    override suspend fun getMovies(page: Int): List<Movie> =
        safe { EuroArchiveProvider.getMovies(page) }.onEach { it.providerName = name }

    private suspend fun mainSeries(page: Int) = super.getTvShows(page)
    override suspend fun getTvShows(page: Int): List<TvShow> {
        val items = safe { mainSeries(page) }
        return items.ifEmpty { safe { EuroArchiveProvider.getTvShows(page) } }.onEach { it.providerName = name }
    }

    private suspend fun mainSearch(q: String,page: Int) = super.search(q,page)
    override suspend fun search(query: String,page: Int): List<AppAdapter.Item> = coroutineScope {
        val primary = async { safe { mainSearch(query,page) } }
        val secondary = async { safe { EuroArchiveProvider.search(query,page) } }
        (primary.await()+secondary.await()).onEach {
            when (it) {
                is Movie -> it.providerName = name
                is TvShow -> it.providerName = name
                else -> Unit
            }
        }.distinctBy { when (it) {
            is Movie -> "m:"+it.id
            is TvShow -> "s:"+it.title.lowercase().trim()
            else -> it.toString()
        } }
    }
    override suspend fun getMovie(id: String) = EuroArchiveProvider.getMovie(id).apply { providerName = name }
    override suspend fun getTvShow(id: String) = (if (usesFilmArchive(id)) EuroArchiveProvider.getTvShow(id) else super.getTvShow(id)).apply { providerName = name }
    override suspend fun getEpisodesBySeason(seasonId: String) =
        if (usesFilmArchive(seasonId)) EuroArchiveProvider.getEpisodesBySeason(seasonId) else super.getEpisodesBySeason(seasonId)
    override suspend fun getServers(id: String,videoType: Video.Type) =
        if (usesFilmArchive(id)) EuroArchiveProvider.getServers(id,videoType) else super.getServers(id,videoType)
}
