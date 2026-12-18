package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Movie
import org.jsoup.nodes.Document
import java.net.URI

internal object Lab204Catalog {
    fun preferred(current: String?, feed: List<String>, other: List<String>): String? =
        Lab194WebFeed.chooseVerified(current, feed.ifEmpty { other })

    fun blocked(name: String) = "$name · HTTP 451 · Accesso non disponibile per motivi legali."
    fun is451(e: Throwable) = generateSequence(e) { it.cause }.take(5).any {
        (it as? retrofit2.HttpException)?.code() == 451 || it.message?.contains("HTTP 451")==true
    }

    fun films(doc: Document,root: String): List<Movie> {
        val scope = doc.select("article, .post-lst li, .movie-item, .ml-item, .film-item, .movies-list .item, .items .item, .movies .post, .movie-card")
        return scope.mapNotNull { item ->
            if (item.closest("nav,footer,aside,.ads,.related") != null) return@mapNotNull null
            val a = item.selectFirst("a.lnk-blk[href], a.ml-mask[href], h2 a[href], h3 a[href], a[href]:has(img), .entry-title a[href]") ?: return@mapNotNull null
            val link = Lab201Playback.url(root.trimEnd('/')+"/",a.attr("href")) ?: return@mapNotNull null
            if (!AdaptiveSourceRules.matchesSameHost(root,link) || URI(link).path.trim('/').isBlank()) return@mapNotNull null
            val img = item.selectFirst("img")
            val title = item.selectFirst(".entry-title,h2,h3,.title")?.text().orEmpty()
                .ifBlank { a.attr("title") }.ifBlank { img?.attr("alt").orEmpty() }.trim()
            if (title.isBlank()) return@mapNotNull null
            val poster = img?.let { tag -> listOf("data-src","data-original","data-lazy-src","src")
                .firstNotNullOfOrNull { key -> tag.attr(key).takeIf { it.isNotBlank() }?.let {
                    runCatching { URI(root).resolve(it).toString() }.getOrNull()?.takeIf(AdaptiveSourceRules::isPublicHttpUrl)
                } } }
            Movie(id=link,title=title,poster=poster,providerName="GuardaFlix")
        }.distinctBy { it.id }
    }

    fun channelUrl(base: String,id: String,provided: String?): String {
        val link = provided?.trim()?.takeIf { it.isNotBlank() } ?: id
        if (AdaptiveSourceRules.isPublicHttpUrl(link)) return link
        if (link.startsWith("/") && !link.startsWith("//")) return base.trimEnd('/')+link
        return base.trimEnd('/')+"/vavoo-iptv/play/"+java.net.URLEncoder.encode(id,"UTF-8")
    }
}
