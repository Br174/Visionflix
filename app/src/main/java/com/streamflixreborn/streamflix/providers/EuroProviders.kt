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
            val img = a.selectFirst("img") ?: a.closest("article,li,.item,.post")?.selectFirst("img")
            val title = a.selectFirst("h2,h3,.title")?.text().orEmpty().ifBlank { a.attr("title") }
                .ifBlank { img?.attr("alt").orEmpty() }.ifBlank { a.text() }.removeSuffix(" streaming").trim()
            if (title.isBlank()) return@mapNotNull null
            Card(url,title,img?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } },path.startsWith("detail/film-"))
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

    internal suspend fun availableAt(root: String): Boolean {
        val url = EuroPages.address(root,archive,false,1)
        return try { EuroPages.cards(read(url,root),archive).isNotEmpty() }
        catch (_: java.io.IOException) { false }
    }

    private fun seriesFallback(id: String) = archive && id.startsWith("series:")
    private suspend fun showDocument(id: String): Document {
        if (!seriesFallback(id)) return read(detail(id))
        val engine = EuroSeriesProvider
        val path = URI(id.removePrefix("series:").substringBefore('#')).rawPath
        require(path.startsWith("/") && !path.startsWith("//"))
        val root = engine.baseUrl
        return read(root.trimEnd('/')+path,root)
    }

    private fun detail(id: String): String {
        val uri = URI(id.substringBefore('#'))
        require(uri.rawPath.startsWith("/") && !uri.rawPath.startsWith("//"))
        return baseUrl.trimEnd('/') + uri.rawPath
    }

    private suspend fun list(page: Int, film: Boolean, q: String = ""): List<EuroPages.Card> {
        val url = EuroPages.address(baseUrl,archive,film,page,q)
        val doc = read(url)
        if (page > 1 && doc.selectFirst("link[rel=canonical]")?.absUrl("href") == EuroPages.address(baseUrl,archive,film,1,q)) return emptyList()
        return EuroPages.cards(doc,archive)
    }

    override suspend fun getMovies(page: Int): List<Movie> = if (!archive) emptyList() else
        list(page,true).filter { it.movie }.map { Movie(id=it.url,title=it.title,poster=it.image,providerName=name) }

    private suspend fun alternate(page: Int, query: String = ""): List<EuroPages.Card> {
        val root = EuroSeriesProvider.baseUrl
        val url = if (query.isBlank()) EuroPages.seriesArchive(root,page)
            else EuroPages.address(root,false,false,page,query)
        return EuroPages.cards(read(url,root),false).map { if (archive) it.copy(url="series:"+it.url) else it }
    }

    @Volatile private var alternateRoot: String? = null
    override fun onEndpointSelectionChanged() { alternateRoot = null }

    private suspend fun shows(page: Int, query: String = ""): List<EuroPages.Card> {
        val root = baseUrl
        if (archive && alternateRoot == root && (page > 1 || query.isNotBlank()) &&
            ProviderEndpointRegistry.diagnosticAddress(name) == null) return alternate(page,query)
        val primary = try { list(page,false,query) } catch (_: java.io.IOException) { null }
        if (!primary.isNullOrEmpty() && query.isBlank() && page == 1) alternateRoot = null
        if (primary != null && (primary.isNotEmpty() || page > 1 || query.isNotBlank())) return primary
        if (ProviderEndpointRegistry.diagnosticAddress(name) != null || (!archive && query.isNotBlank())) return primary.orEmpty()
        return alternate(page,query).also {
            if (archive && page == 1 && query.isBlank() && it.isNotEmpty()) alternateRoot = root
        }
    }

    override suspend fun getTvShows(page: Int) = shows(page).filterNot { it.movie }
        .map { TvShow(id=it.url,title=it.title,poster=it.image,providerName=name) }

    override suspend fun getHome(): List<Category> = coroutineScope {
        val movies = async { try { getMovies(1) } catch (_: java.io.IOException) { emptyList() } }
        val series = try { getTvShows(1) } catch (_: java.io.IOException) { emptyList() }
        val films = movies.await()
        if (series.isEmpty() && films.isEmpty())
            throw java.io.IOException("$name non raggiungibile. Controlla l'indirizzo nelle impostazioni del provider.")
        buildList {
            if (series.isNotEmpty()) add(Category(if (seriesFallback(series.first().id))
                "Serie TV · archivio alternativo Eurostreaming Serie" else "Serie TV",series))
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
        val seasons = EuroPages.rows(doc).map { it.season }.distinct().sorted().map { Season(id="$id#s$it",number=it) }
        return TvShow(id=id,title=title(doc),poster=poster(doc),overview=doc.selectFirst("meta[name=description]")?.attr("content"),providerName=name,seasons=seasons)
    }
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        val number = seasonId.substringAfterLast("#s").toInt()
        return EuroPages.rows(showDocument(seasonId)).filter { it.season==number }.sortedBy { it.episode }.map {
            Episode(id=seasonId+"e"+it.episode,number=it.episode,title=it.title.ifBlank { "Episodio "+it.episode })
        }
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        if ('#' !in id && videoType !is Video.Type.Episode) {
            val url = detail(id)
            val native = runCatching { Lab201Playback.links(showDocument(id),url) }.getOrDefault(emptyList())
            val extra = if (archive) runCatching { AdaptiveCinemaProvider.getServers(url,videoType) }.getOrDefault(emptyList()) else emptyList()
            return (extra + native).distinctBy { it.src }
        }
        val key = if ('#' in id) id.substringAfterLast('#') else (videoType as Video.Type.Episode).let { "s"+it.season.number+"e"+it.number }
        val row = EuroPages.rows(showDocument(id)).firstOrNull { "s"+it.season+"e"+it.episode == key } ?: return emptyList()
        return row.links.map { (url,label) -> Video.Server(id=url,name=label,src=url) }
    }
    override suspend fun getVideo(server: Video.Server): Video {
        require(AdaptiveSourceRules.isPublicHttpUrl(server.src))
        if (Lab201Playback.direct(server.src)) return Video(source=server.src)
        return if (server.id.startsWith("adaptive-")) AdaptiveCinemaProvider.getVideo(server) else Extractor.extract(server.src,server)
    }
    override suspend fun getGenre(id: String,page: Int): Genre {
        if (id != "euro:archive") return Genre(id,"")
        val rows = alternate(page).map { TvShow(id=it.url,title=it.title,poster=it.image,providerName=name) }
        return Genre(id,"Archivio serie TV",rows)
    }
    override suspend fun getPeople(id: String,page: Int) = People(id,"")
}
