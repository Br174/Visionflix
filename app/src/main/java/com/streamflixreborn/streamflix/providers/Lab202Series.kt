package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.TvShow
import org.jsoup.nodes.Document
import java.net.URI

internal object Lab202Series {
    fun cards(doc: Document, root: String): List<TvShow> =
        doc.select("a[href]").mapNotNull { a ->
            val link = Lab201Playback.url(root.trimEnd('/')+"/",a.attr("href")) ?: return@mapNotNull null
            if (!AdaptiveSourceRules.matchesSameHost(root,link) && Lab194WebFeed.engine(link)!="GuardaSerie") return@mapNotNull null
            val path = URI(link).rawPath.trimEnd('/')
            if (!Regex("""/(?:[a-zA-Z0-9_-]+/)*\d+-[^/]+\.html""").matches(path) &&
                !Regex("""/(?:serie|serie-tv|tvshows|series)/[^/]+""").matches(path)) return@mapNotNull null
            val img = a.selectFirst("img") ?: a.closest("article,li,.ml-item,.item,.poster,.card")?.selectFirst("img")
            val title = a.attr("data-title").ifBlank { a.attr("aria-label") }.ifBlank { img?.attr("alt").orEmpty() }
                .ifBlank { a.attr("title") }.ifBlank { a.text() }.trim()
            if (title.isBlank() || title.lowercase() in setOf("riproduci","altre info","guarda","streaming")) return@mapNotNull null
            val poster = img?.let { it.attr("data-src").ifBlank { it.attr("data-original") }.ifBlank { it.attr("data-lazy-src") }.ifBlank { it.attr("src") } }?.let { runCatching { URI(root).resolve(it).toString() }.getOrNull()?.takeIf(AdaptiveSourceRules::isPublicHttpUrl) }
            TvShow(id=root.trimEnd('/')+URI(link).rawPath,title=title,poster=poster,providerName="GuardaSerie")
        }.sortedByDescending { !it.poster.isNullOrBlank() }.distinctBy { it.id }

    fun episodes(doc: Document): Map<Int,List<Int>> {
        val result = linkedMapOf<Int,MutableSet<Int>>()
        doc.select("[data-num], [data-episode], a[data-link], .ep-item").forEach { el ->
            val raw = el.attr("data-num").ifBlank { el.attr("data-episode") }.ifBlank { el.text() }
            val pair = Regex("""(?i)(?<!\d)s?(\d{1,2})\s*[x×e]\s*(\d{1,3})(?!\d)""").find(raw)
            val group = el.closest("[data-season], [id^=season-], [id^=season_], [id^=stagione-]")
            val season = pair?.groupValues?.get(1)?.toIntOrNull()
                ?: group?.attr("data-season")?.toIntOrNull()
                ?: group?.id()?.takeLastWhile { it.isDigit() }?.toIntOrNull() ?: return@forEach
            val episode = pair?.groupValues?.get(2)?.toIntOrNull() ?: raw.trim().toIntOrNull() ?: return@forEach
            result.getOrPut(season) { sortedSetOf() }.add(episode)
        }
        return result.mapValues { it.value.toList() }
    }
}
