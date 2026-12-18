package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import org.jsoup.nodes.Document
import org.jsoup.Jsoup
import java.net.URI
import java.text.Normalizer
import kotlinx.coroutines.*

internal object Lab204Alta {
    private val article = Regex("""(?:^|/)(\d+)-[^/]+\.html$""")
    private val published = Regex("""(?i)(?:https:)?//v\.vidxgo\.co/(?:t/)?\d{2,12}(?:/\d{1,3}/\d{1,4})?/?(?:\?[^"'<>\s\\]*)?(?=$|[\s"'<>\\)])""")
    fun articleId(url: String): String? = runCatching { article.find(URI(url.substringBefore('#')).path)?.groupValues?.get(1) }.getOrNull()
    fun sameArticle(first: String, second: String): Boolean {
        val key = articleId(first)
        return key != null && articleId(second) == key
    }
    fun cleaned(title: String) = Lab201Playback.title(title.replace(
        Regex("""(?i)\s+streaming(?:\s+(?:ita|hd|gratis))?(?:\s*[-|–]\s*.*)?$"""),"")).trim()
    private fun key(title: String) = Normalizer.normalize(cleaned(title),Normalizer.Form.NFD)
        .lowercase().replace(Regex("""[^\p{L}\p{N}]"""),"")
    data class Hit(val path: String, val title: String, val year: Int?, val series: Boolean)
    fun match(id: String,title: String,year: Int?,series: Boolean,rows: List<Hit>): String? {
        val candidates = rows.filter { it.series == series }.distinctBy { it.path }
        candidates.firstOrNull { sameArticle(id,it.path) }?.let { return it.path }
        val wanted = key(title)
        if (wanted.isBlank() || year == null) return null
        return candidates.filter { key(it.title)==wanted && it.year==year }.singleOrNull()?.path
    }

    // Only the player declared on this title page. Never execute inline strings.
    fun enrich(doc: Document, page: String): Document {
        val refs = linkedSetOf<String>()
        val excluded = "aside,footer,nav,.ads,.trailer,#trailer,.related,.recommendations"
        for (el in doc.select("iframe, a[href], [data-player], [data-iframe], [data-video], [data-lazy-src], [data-embed-url], [data-player-src], [data-stream], [data-url], [data-src], [data-link], [data-embed], [data-player-url]")) {
            if (el.closest(excluded)!=null) continue
            for (attr in el.attributes()) {
                if (attr.key !in listOf("src","href","srcdoc") && !attr.key.startsWith("data-")) continue
                val raw = attr.value.trim().replace("\\/","/")
                published.findAll(raw).forEach { refs.add(it.value) }
                if (el.tagName() in setOf("video","iframe","source") && (attr.key.startsWith("data-") || attr.key=="src")) {
                    Lab201Playback.url(page,raw)?.takeIf(Lab201Playback::direct)?.let(refs::add)
                }
            }
        }
        if (refs.none { "vidxgo.co" in it }) for (el in doc.select("script:not([src]),noscript")) {
            if (el.closest(excluded)!=null) continue
            val raw = el.html().replace("\\/","/").replace("\\u002F","/",true)
            if (raw.length > 300000 || !raw.contains("vidxgo.co",true)) continue
            val links = published.findAll(raw).map { it.value }.toList()
            if (links.map { it.substringAfter(".co/").removePrefix("t/").substringBefore('/').substringBefore('?') }.distinct().size==1)
                refs.addAll(links)
        }
        val normalized = refs.mapNotNull { Lab201Playback.url(page,it) }.distinct()
        val known = doc.select("iframe[src]").map { it.attr("src") }.toSet()
        normalized.filterNot { it in known }.take(30).forEach {
            doc.body().appendElement("iframe").attr("src",it)
        }
        return doc
    }

    fun discover(doc: Document, page: String, type: Video.Type): List<Video.Server> {
        enrich(doc,page)
        val links = when (type) {
            is Video.Type.Movie -> Lab201Playback.links(doc,page).filterNot {
                val u = URI(it.src)
                u.host.equals("v.vidxgo.co",true) && u.path.trim('/').contains('/')
            }
            is Video.Type.Episode -> Lab201Playback.episode(doc,page,type.season.number,type.number) +
                Lab203Player.episode(doc,page,type.season.number,type.number)
        }
        return links.filter { it.src != page }.distinctBy { it.src }
    }

    suspend fun rendered(page: String,type: Video.Type): List<Video.Server> {
        if (articleId(page)==null || URI(page).scheme!="https") return emptyList()
        return Lab195ScrollArchive.snapshot(page) { html ->
            val doc = Jsoup.parse(html,page)
            discover(doc,page,type)
        }
    }
}
