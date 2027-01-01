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
        URI(link).path.orEmpty().lowercase().let { it.endsWith(".mp4") || it.endsWith(".m3u8") || it.endsWith(".mpd") }

    fun server(link: String) = Video.Server(id=link, name=URI(link).host.removePrefix("www."), src=link)

    fun maxstream(base: String, raw: String): String? {
        val link = url(base, raw) ?: return null
        val uri = URI(link)
        if (uri.rawUserInfo != null || uri.port != -1 || uri.path.orEmpty().trim('/').isBlank()) return null
        return link.takeIf { uri.host.lowercase().removePrefix("www.") == "maxstream.video" }
    }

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
        val maxLinks = scope.select(".video-player a[href], .episode a[href], .ep-item a[href], .player a[href], .mirrors a[href], .movieplay a[href], table.tableinside a[href], .video-player [data-url], .player [data-player]")
            .filter { it.closest("aside, footer, nav, .ads, .advertisement, .banner, .social, .trailer, #trailer, .download, .downloads") == null }
            .mapNotNull { el ->
                listOf("href", "data-url", "data-player").firstNotNullOfOrNull { key ->
                    maxstream(base, el.attr(key))
                }?.let { server(it) }
            }
        return (native + Lab203Player.embedded(scope,base) + maxLinks).distinctBy { it.src }.sortedByDescending { direct(it.src) }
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

    internal fun relayLinks(doc: org.jsoup.nodes.Document, link: String): List<Video.Server> {
        val known = setOf("mixdrop","mxdrop","m1xdrop","miixdrop","miiixdrop","maxstream","deltabit","supervideo","streamtape")
        val declared = doc.select("a[href],meta[http-equiv=refresh],video source, video[src]").mapNotNull { el ->
            if (el.closest("nav,footer,aside,.ads,.banner,.related") != null) return@mapNotNull null
            val raw = when (el.tagName()) {
                "meta" -> el.attr("content").substringAfter(';',"").substringAfter('=',"").trim().trim('"',39.toChar())
                "a" -> el.attr("href")
                else -> el.attr("src")
            }
            val next = url(link,raw) ?: return@mapNotNull null
            if (URI(next).scheme != "https") return@mapNotNull null
            if (direct(next) || URI(next).host.lowercase().removePrefix("www.").substringBefore('.') in known)
                server(next) else null
        }
        return (Lab210Page.media(doc,link)+links(doc,link)+declared).filter { it.src != link }.distinctBy { it.src }.sortedByDescending { direct(it.src) }
    }

    private fun declaredPlayer(link: String): List<Video.Server> {
        val req = okhttp3.Request.Builder().url(link).build()
        return redirectClient.newCall(req).execute().use { r ->
            if (r.isRedirect) {
                val redirect = url(link,r.header("Location").orEmpty()) ?: return@use emptyList()
                if (URI(link).scheme=="https" && URI(redirect).scheme!="https") return@use emptyList()
                return@use listOf(server(redirect))
            }
            if (!r.isSuccessful) throw java.io.IOException("HTTP "+r.code)
            if(r.header("Content-Disposition").orEmpty().contains("attachment",true)) return@use emptyList()
            val detected=Lab209Compatibility.mime(link,r.header("Content-Type"))
            if(detected in setOf("video/mp4","application/x-mpegURL","application/dash+xml"))
                return@use listOf(server(link).apply { video=Video(source=link,type=detected) })
            val doc = org.jsoup.Jsoup.parse(r.peekBody(650000L).string(),link)
            relayLinks(doc,link)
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
        val seen = linkedSetOf<String>()
        val pending = java.util.ArrayDeque<String>()
        pending.add(target ?: link)
        if (target != null && target != link) pending.add(link)
        while (pending.isNotEmpty() && seen.size < 3) {
            val current = pending.removeFirst()
            if (!seen.add(current)) continue
            val options = try { declaredPlayer(current) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { if(e.message?.startsWith("HTTP ")==true) throw e; failure = e; continue }
            for (next in options.take(4)) {
                next.video?.let { return it }
                if (next.src in seen) continue
                if (direct(next.src)) return Video(source=next.src)
                try { return com.streamflixreborn.streamflix.extractors.Extractor.extract(next.src,next) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { failure = e }
                if (URI(next.src).host.removePrefix("www.").substringBefore('.') in
                    setOf("clicka","deltabit","mixdrop","mxdrop","maxstream","uprot"))
                    pending.add(next.src)
            }
        }
        if(bridge(link)!=null && target==null && failure==null) throw IllegalStateException("RELAY_NO_MEDIA")
        throw failure ?: IllegalStateException("Collegamento al lettore non disponibile")
    }

    fun title(value: String) = value.trim().replace(
        Regex("""(?i)\s*(?:\[(?:ita|hd|full hd|4k|ita hd|\d{4})]|\((?:ita|hd|\d{4})\))\s*$"""),"").trim()
}
