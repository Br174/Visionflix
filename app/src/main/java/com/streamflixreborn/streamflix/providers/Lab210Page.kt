package com.streamflixreborn.streamflix.providers

import java.net.URI
import org.jsoup.nodes.Document
import com.streamflixreborn.streamflix.models.Video

internal object Lab210Page {
    fun allowed(link:String):Boolean = runCatching {
        val u=URI(link)
        val host=u.host.lowercase()
        u.scheme=="https" && u.userInfo==null && u.port in listOf(-1,443) &&
            (host in setOf("uprot.net","www.uprot.net") && u.path.startsWith("/ms") ||
             host=="maxstream.video" || host.endsWith(".maxstream.video"))
    }.getOrDefault(false)

    fun offer(link:String,external:Boolean,reason:Throwable):String? {
        if(external || !allowed(link)) return null
        return link.takeIf { generateSequence(reason){ it.cause }.take(5).any { it.message=="RELAY_NO_MEDIA" } }
    }

    fun media(doc:Document,base:String):List<Video.Server> =
        doc.select("video[src],video[data-src],video source[src],video source[data-src]").mapNotNull { el ->
            if(el.closest("aside,footer,nav,.ads,.trailer,#trailer,.banner,[download]")!=null) return@mapNotNull null
            val raw=el.attr("data-src").ifBlank { el.attr("src") }
            val url=Lab201Playback.url(base,raw) ?: return@mapNotNull null
            if(!url.startsWith("https://") || url==base) return@mapNotNull null
            val type=Lab209Compatibility.mime(url,el.attr("type").ifBlank { el.closest("video")?.attr("type").orEmpty() }) ?: return@mapNotNull null
            if(type !in setOf("application/x-mpegURL","application/dash+xml","video/mp4")) return@mapNotNull null
            Lab201Playback.server(url).apply { video=Video(source=url,type=type) }
        }.distinctBy { it.src }
}
