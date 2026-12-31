package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.*
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal object CbUnoPage {
    private val pair = Regex("""(?i)^\s*S?(\d{1,3})\s*[x×e]\s*(\d{1,4})(?!\d)""")
    private val excluded = "aside, footer, nav, .ads, .advertisement, .banner, .social, .trailer, #trailer, .related, .recommendations, .promo-carousel, [id*=trailer], [class*=trailer]"
    fun title(doc: Document): String {
        val raw = doc.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("article h2, #dle-content h2, h2")?.text().orEmpty()
        return raw.replace(Regex("""(?:\s*\[[^]]+]|\s*\(\d{4}\))+\s*$"""), "").trim()
            .ifBlank { throw IllegalStateException("CBUNO_PAGE") }
    }
    fun poster(doc: Document) = doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { it.isNotBlank() }
        ?: doc.selectFirst(".poster img, .full-poster img, article img")?.absUrl("src")
    fun overview(doc: Document) = doc.selectFirst("[itemprop=description], .full-text, .description, .trama")?.text()
        ?: doc.selectFirst("meta[name=description]")?.attr("content")

    fun seriesUrl(root: String, page: Int): String =
        root.trimEnd('/') + "/serie-tv-streaming/" + if (page > 1) "page/$page/" else ""

    private val seasonLabel = Regex("""(?i)\bstagione\s*(\d{1,3})\b""")
    private val episodeLabel = Regex("""(?i)^(?:episodio|ep\.?)\s*(\d{1,4})\b""")

    fun series(doc: Document): List<TvShow> {
        val scope = doc.selectFirst("#dle-content") ?: doc
        val seen = hashSetOf<String>()
        return scope.select("h3 a[href], h2 a[href], article .title a[href]").mapNotNull { link ->
            if (link.closest(excluded) != null) return@mapNotNull null
            val title = link.text().trim().ifBlank { link.attr("title").trim() }
            val url = link.absUrl("href")
            val card = link.closest("article, .shortstory, .short, .movie-item, .th-item, .item-film, .card.mp-post, #dle-content > div")
                ?: link.parent()?.parent()
            if (!seasonLabel.containsMatchIn(title) && !title.contains("Serie TV", true) &&
                !card?.text().orEmpty().contains("Serie TV/", true)) return@mapNotNull null
            if (title.isBlank() || !url.startsWith("http") || !seen.add(url)) return@mapNotNull null
            val image = card?.selectFirst("img")
            val poster = listOf("data-src", "data-original", "data-lazy-src", "src")
                .firstNotNullOfOrNull { key -> image?.absUrl(key)?.takeIf { it.startsWith("http") } }
            TvShow(id=url, title=title, poster=poster)
        }
    }

    fun rows(doc: Document): Map<Pair<Int, Int>, List<Element>> {
        val result = linkedMapOf<Pair<Int,Int>, MutableList<Element>>()
        val pageSeason = sequenceOf(doc.selectFirst("h1")?.text(), doc.selectFirst("meta[property=og:title]")?.attr("content"), doc.title())
            .firstNotNullOfOrNull { seasonLabel.find(it.orEmpty())?.groupValues?.get(1)?.toIntOrNull() }
        for (el in doc.select("li, [data-episode], [data-num], .ep-item, .episode, .episodes li, .seasons li, tr, a[data-link], #dle-content p")) {
            if (el.closest(excluded) != null) continue
            val label = el.attr("data-episode").ifBlank { el.attr("data-num") }.ifBlank { el.text() }.trim()
            val named = episodeLabel.find(label)?.groupValues?.get(1)?.toIntOrNull()
            if (el.tagName() == "li" && named == null && !el.hasAttr("data-episode") && !el.hasAttr("data-num") &&
                el.closest(".episodes, .seasons, .episode, .ep-item") == null && !pair.containsMatchIn(label)) continue
            val m = pair.find(label)
            val group = el.closest("[data-season], [id^=season-], [id^=season_], [id^=stagione-]")
            val season = m?.groupValues?.get(1)?.toIntOrNull() ?: group?.attr("data-season")?.toIntOrNull()
                ?: group?.id()?.dropWhile { !it.isDigit() }?.toIntOrNull() ?: pageSeason ?: continue
            val number = m?.groupValues?.get(2)?.toIntOrNull() ?: named ?: label.toIntOrNull() ?: continue
            val row = el.closest("li, tr, .episode, .ep-item") ?: el
            if (row.select("[data-episode], [data-num]").size > 1 && row !== el) {
                result.getOrPut(season to number) { mutableListOf() }.add(el)
            } else if (row.select("[data-episode], [data-num]").size <= 1) {
                result.getOrPut(season to number) { mutableListOf() }.add(row)
            }
        }
        return result
    }

    fun readers(doc: Document, page: String, episode: Pair<Int, Int>?): List<Video.Server> {
        val regions = if (episode == null) listOf(doc) else rows(doc)[episode]
            ?: throw IllegalStateException("CBUNO_EPISODE")
        val results = regions.distinct().flatMap { region ->
            val copy = region.clone()
            copy.select(excluded).remove()
            val links = Lab201Playback.links(copy, page)
            val declared = copy.select(".player a[href], .mirrors a[href], .movieplay a[href], .video-player a[href], .player [data-player], .player [data-url], .mirrors [data-url], .video-player [data-url], video a[href], .episode a[href], .ep-item a[href]").mapNotNull { el ->
                val url = listOf("data-player","data-url","href").firstNotNullOfOrNull { key ->
                    Lab201Playback.url(page, el.attr(key))
                } ?: return@mapNotNull null
                if (Lab201Playback.direct(url) || Lab201Playback.bridge(url) != null ||
                    (el.closest(".player, .mirrors, .movieplay, .video-player") != null && el.hasAttr("data-url")))
                    Lab201Playback.server(url) else null
            }
            links + declared
        }.filter { server ->
            val host = java.net.URI(server.src).host.orEmpty().lowercase()
            server.src != page && listOf("youtube.com","youtu.be","youtube-nocookie.com").none { host == it || host.endsWith("." + it) }
        }.distinctBy { it.src }.sortedByDescending { Lab201Playback.direct(it.src) }
        if (results.isEmpty()) throw IllegalStateException("CBUNO_NO_READER")
        return results
    }
}
