package com.streamflixreborn.streamflix.providers

import org.jsoup.nodes.Document
import java.net.URI

internal object Lab209Compatibility {
    fun manual(raw:String):String? {
        val text=raw.trim()
        if(text.isEmpty() || text.startsWith("/") || text.any { it.isWhitespace() }) return null
        val link=if("://" in text) text else "https://"+text
        return runCatching {
            val uri=URI(link)
            if(uri.userInfo!=null || uri.rawQuery!=null || uri.fragment!=null || uri.host.isNullOrBlank() ||
                uri.port>65535 || uri.port==0 || !AdaptiveSourceRules.isPublicHttpUrl(link)) null
            else link.trimEnd('/')
        }.getOrNull()
    }

    fun mime(url:String,declared:String?):String? {
        val type=declared?.substringBefore(';')?.lowercase()?.trim()
        val path=runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("")
        return when {
            path.endsWith(".m3u8") -> "application/x-mpegURL"
            path.endsWith(".mpd") -> "application/dash+xml"
            path.endsWith(".mp4") -> "video/mp4"
            type in setOf("hls","m3u8","application/x-mpegurl","application/vnd.apple.mpegurl","audio/mpegurl","audio/x-mpegurl") -> "application/x-mpegURL"
            type in setOf("mpd","dash","application/dash+xml") -> "application/dash+xml"
            type=="mp4" || type=="video/mp4" -> "video/mp4"
            type in setOf("","application/octet-stream") -> null
            else -> declared
        }
    }

    fun altaTitle(doc:Document, fallback:String):String {
        val title=doc.selectFirst("#single .data h1,article h1,main h1,h1[itemprop=name]")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: fallback
        return Lab204Alta.cleaned(title.replace(Regex("""(?i)\s*[-|–]\s*altadefinizione.*$"""),""))
            .replace(Regex("""\s*\((?:19|20)\d{2}\)\s*$"""),"").trim().ifBlank { fallback }
    }
    fun poster(doc:Document):String? = doc.select("meta[property=og:image],.fix img,.poster img,img[itemprop=image]").firstNotNullOfOrNull { tag ->
        listOf("content","data-src","src").firstNotNullOfOrNull { key -> tag.absUrl(key).takeIf(AdaptiveSourceRules::isPublicHttpUrl) }
    }
    fun overview(doc:Document):String? = doc.select("[itemprop=description],.sbox .entry-content p,.trama,.plot,meta[property=og:description],meta[name=description]").firstNotNullOfOrNull {
        it.text().ifBlank { it.attr("content") }.trim().takeIf { t -> t.isNotEmpty() }
    }
    fun actors(doc:Document):List<Pair<String,String>> =
        doc.select("p.meta_dd.limpiar:has(b.icon-male) a[href], [itemprop=actor] a[href], a[itemprop=actor][href], .cast a[href], .actors a[href], a[href*=/attore/], a[href*=/attori/]").mapNotNull { a ->
            val actor=a.text().trim().ifBlank { a.attr("title").trim() }
            val url=a.absUrl("href")
            if(actor.isBlank() || !AdaptiveSourceRules.matchesSameHost(doc.location(),url)) null else url to actor
        }.distinctBy { it.second.lowercase() }
}
