package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import org.jsoup.nodes.Element
import java.net.URI

internal object Lab201Playback {
    fun url(base: String, raw: String): String? {
        val value = raw.trim()
        if (value.isBlank() || value.startsWith("#")) return null
        val resolved = runCatching { URI(base).resolve(value).toASCIIString() }.getOrNull() ?: return null
        return resolved.takeIf { AdaptiveSourceRules.isPublicHttpUrl(it) &&
            URI(it).host.lowercase().substringBefore('.') !in setOf("ads","banner","adserver") &&
            !URI(it).path.orEmpty().lowercase().endsWith(".jpg") }
    }

    fun page(root: String, id: String, name: String): String {
        val resolved = requireNotNull(url(root.trimEnd('/')+"/",id.substringBefore('#')))
        val u = URI(resolved)
        require(AdaptiveSourceRules.matchesSameHost(root,resolved) || Lab194WebFeed.engine(resolved) == name) { "Scheda di un altro provider" }
        return if (Lab194WebFeed.engine(resolved) == name && Lab194WebFeed.engine(root) == name)
            root.trimEnd('/') + u.rawPath + (u.rawQuery?.let { "?"+it } ?: "")
        else resolved
    }

    fun direct(link: String): Boolean = AdaptiveSourceRules.isPublicHttpUrl(link) &&
        URI(link).path.orEmpty().lowercase().let { it.endsWith(".mp4") || it.endsWith(".m3u8") }

    fun server(link: String) = Video.Server(id=link, name=URI(link).host.removePrefix("www."), src=link)

    fun links(scope: Element, base: String): List<Video.Server> {
        val nodes = scope.select("video[src], video source[src], video source[data-src], iframe, .player[data-src], .mirrors [data-link], ._player-mirrors [data-link], [data-embed], [data-player-url], a[data-link], [data-video]")
        val native = nodes.mapNotNull { el ->
            if (el.closest("aside, footer, nav, .ads, .advertisement, .banner, .social, .trailer, #trailer") != null) return@mapNotNull null
            val link = listOf("data-src","data-lazy-src","data-embed","data-player-url","data-link","data-video","src")
                .firstNotNullOfOrNull { key -> url(base,el.attr(key))?.takeIf {
                    it != base && (key == "src" || el.attr(key).contains('/') || direct(it))
                } } ?: return@mapNotNull null
            if (el.tagName() in setOf("video","source") && !direct(link)) return@mapNotNull null
            if (URI(link).host.removePrefix("www.") in setOf("youtube.com","youtu.be","youtube-nocookie.com")) return@mapNotNull null
            server(link)
        }
        return (native + Lab203Player.embedded(scope,base)).distinctBy { it.src }.sortedByDescending { direct(it.src) }
    }

    fun episode(scope: Element, base: String, season: Int, number: Int): List<Video.Server> {
        val pane = scope.selectFirst("#season-$season, #season_$season, #stagione-$season")
        val item = pane?.select("[data-num], [data-episode], a[data-link]")?.firstOrNull {
            val label = it.attr("data-num").ifBlank { it.attr("data-episode") }.ifBlank { it.text() }
            val parts = label.lowercase().trim().removePrefix("s").split('x','×','e').map { it.trim() }
            (parts.size == 1 || parts.first().toIntOrNull() == season) && parts.last().toIntOrNull() == number
        } ?: scope.select("[data-num], [data-episode], a[data-link], .ep-item").firstOrNull {
            val raw = it.attr("data-num").ifBlank { it.attr("data-episode") }.ifBlank { it.text() }
            Regex("""(?i)(?<!\d)s?0*${season}\s*[x×e]\s*0*${number}(?!\d)""").containsMatchIn(raw)
        } ?: scope.selectFirst("[data-season='$season'][data-episode='$number']") ?: return emptyList()
        val row = item.closest("li, tr, .episode") ?: item
        return links(row,base)
    }

    fun bridge(link: String): String? {
        if (!AdaptiveSourceRules.isPublicHttpUrl(link)) return null
        val u = URI(link)
        val host = u.host.lowercase().removePrefix("www.")
        return when {
            host == "uprot.net" && u.path.startsWith("/ms") -> "maxstream"
            host == "clicka.cc" && u.path.startsWith("/mix/") -> "mixdrop"
            else -> null
        }
    }

    private val redirectClient by lazy {
        okhttp3.OkHttpClient.Builder().dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
            .followRedirects(false).followSslRedirects(false)
            .callTimeout(5,java.util.concurrent.TimeUnit.SECONDS).build()
    }

    private fun mixTarget(link: String): String? {
        val req = okhttp3.Request.Builder().url(link).build()
        return redirectClient.newCall(req).execute().use { response ->
            val candidates = if (response.isRedirect) listOfNotNull(response.header("Location"))
            else if (response.isSuccessful) {
                val doc = org.jsoup.Jsoup.parse(response.peekBody(512000L).string(),link)
                doc.select("a[href],iframe[src],iframe[data-src]").map {
                    it.attr("href").ifBlank { it.attr("data-src") }.ifBlank { it.attr("src") }
                }
            } else emptyList()
            candidates.mapNotNull { url(link,it) }.firstOrNull {
                val u = URI(it)
                u.host.removePrefix("www.").substringBefore('.') in setOf("mixdrop","mxdrop","m1xdrop","miiixdrop","miixdrop") &&
                    (u.path.startsWith("/e/") || u.path.startsWith("/f/"))
            }
        }
    }

    private fun declaredPlayer(link: String): List<Video.Server> {
        val req = okhttp3.Request.Builder().url(link).build()
        return redirectClient.newCall(req).execute().use { r ->
            if (r.isRedirect) {
                val redirect = url(link,r.header("Location").orEmpty()) ?: return@use emptyList()
                if (URI(link).scheme=="https" && URI(redirect).scheme!="https") return@use emptyList()
                return@use listOf(server(redirect))
            }
            if (!r.isSuccessful || r.header("Content-Type").orEmpty().contains("video/",true)) return@use emptyList()
            val doc = org.jsoup.Jsoup.parse(r.peekBody(650000L).string(),link)
            links(doc,link).filter { it.src != link }
        }
    }

    suspend fun video(server: Video.Server): Video {
        val link = server.src
        require(AdaptiveSourceRules.isPublicHttpUrl(link))
        if (direct(link)) return Video(source=link)
        val target = try {
            when (bridge(link)) {
                "maxstream" -> CB01Provider.resolveMaxstreamUrl(link)?.takeIf {
                    AdaptiveSourceRules.isPublicHttpUrl(it) && URI(it).host.removePrefix("www.").substringBefore('.') == "maxstream"
                }
                "mixdrop" -> mixTarget(link)
                else -> link
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (_: Exception) { null }
        var failure: Exception? = null
        if (target != null) {
            try { return com.streamflixreborn.streamflix.extractors.Extractor.extract(target,server.copy(src=target)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { failure = e }
        }
        // Only inspect markup published by this specific player. No title searches.
        for (next in declaredPlayer(target ?: link).take(4)) {
            if (next.src == link || next.src == target) continue
            if (direct(next.src)) return Video(source=next.src)
            try { return com.streamflixreborn.streamflix.extractors.Extractor.extract(next.src,next) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { failure = e }
        }
        throw failure ?: IllegalStateException("Collegamento al lettore non disponibile")
    }

    fun title(value: String) = value.trim().replace(
        Regex("""(?i)\s*(?:\[(?:ita|hd|full hd|4k|ita hd|\d{4})]|\((?:ita|hd|\d{4})\))\s*$"""),"").trim()
}
