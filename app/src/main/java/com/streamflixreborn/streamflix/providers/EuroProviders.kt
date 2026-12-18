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

    fun cards(doc: Document, archive: Boolean): List<Card> {
        val selector = if (archive) "a[href*=/detail/]" else "h2 a[href], h3 a[href], a[href]:has(h2), article a[href]:has(img)"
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
        val pattern = Regex("""(?<!\d)(\d{1,2})\s*[xX×]\s*(\d{1,3})(?!\d)""")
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

    private suspend fun read(url: String): Document = withContext(Dispatchers.IO) {
        require(AdaptiveSourceRules.matchesSameHost(baseUrl,url))
        val response = Jsoup.connect(url).userAgent("Mozilla/5.0 (Android) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36")
            .timeout(8000).maxBodySize(3_000_000).followRedirects(false).execute()
        if (response.statusCode()!=200) throw java.io.IOException("Risposta non valida")
        response.parse()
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

    override suspend fun getTvShows(page: Int) = list(page,false).filterNot { it.movie }
        .map { TvShow(id=it.url,title=it.title,poster=it.image,providerName=name) }

    override suspend fun getHome(): List<Category> = buildList {
        val shows = try { getTvShows(1) } catch (_: java.io.IOException) { emptyList() }
        if (shows.isNotEmpty()) add(Category("Serie TV",shows))
        val films = try { getMovies(1) } catch (_: java.io.IOException) { emptyList() }
        if (films.isNotEmpty()) add(Category("Film",films))
    }

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        if (query.isBlank()) return getTvShows(page) + getMovies(page)
        return list(page,false,query).map { c ->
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
        val doc = read(detail(id))
        val seasons = EuroPages.rows(doc).map { it.season }.distinct().sorted().map { Season(id="$id#s$it",number=it) }
        return TvShow(id=id,title=title(doc),poster=poster(doc),overview=doc.selectFirst("meta[name=description]")?.attr("content"),providerName=name,seasons=seasons)
    }
    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        val number = seasonId.substringAfterLast("#s").toInt()
        return EuroPages.rows(read(detail(seasonId))).filter { it.season==number }.sortedBy { it.episode }.map {
            Episode(id=seasonId+"e"+it.episode,number=it.episode,title=it.title.ifBlank { "Episodio "+it.episode })
        }
    }
    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        if ('#' !in id) return if (archive) AdaptiveCinemaProvider.getServers(detail(id),videoType) else emptyList()
        val key = id.substringAfterLast('#')
        val row = EuroPages.rows(read(detail(id))).firstOrNull { "s"+it.season+"e"+it.episode == key } ?: return emptyList()
        return row.links.map { (url,label) -> Video.Server(id=url,name=label,src=url) }
    }
    override suspend fun getVideo(server: Video.Server): Video {
        require(AdaptiveSourceRules.isPublicHttpUrl(server.src))
        return if (server.id.startsWith("adaptive-")) AdaptiveCinemaProvider.getVideo(server) else Extractor.extract(server.src,server)
    }
    override suspend fun getGenre(id: String,page: Int) = Genre(id,"")
    override suspend fun getPeople(id: String,page: Int) = People(id,"")
}
