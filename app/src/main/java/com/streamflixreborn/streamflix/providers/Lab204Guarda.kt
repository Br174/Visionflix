package com.streamflixreborn.streamflix.providers

import org.jsoup.nodes.Document
import java.net.URI
import com.streamflixreborn.streamflix.models.*

internal object Lab204Guarda {
    const val root = "https://www.guardaflix.org"
    fun modern(base:String) = base.trimEnd('/') in setOf(root,"https://guardaflix.org")
    fun migrate(name:String,value:String?) = value?.takeUnless {
        name=="GuardaFlix" && it.trimEnd('/')=="https://guardaplay.store"
    }
    fun listing(base:String,path:String,page:Int):String {
        require(modern(base) && path in setOf("films","series","nuove-uscite","brividi-e-suspense") && page>0)
        return base.trimEnd('/')+"/"+path+if(page==1) "" else "?page=$page"
    }
    fun cards(doc:Document,base:String):List<Show> {
        val seen=hashSetOf<String>()
        return doc.select("a[href]").mapNotNull { a ->
            val link=Lab201Playback.url(base+"/",a.attr("href")) ?: return@mapNotNull null
            val path=URI(link).path ?: return@mapNotNull null
            if (!AdaptiveSourceRules.matchesSameHost(base,link) || !path.matches(Regex("/(film|serie-tv)-streaming/tt[0-9]+/?"))) return@mapNotNull null
            val img=a.selectFirst("img")
            val title=img?.attr("alt").orEmpty().ifBlank { a.attr("title") }.ifBlank {
                a.selectFirst("h2,h3,.title")?.text().orEmpty()
            }.ifBlank { a.text().replace(Regex("""^\d{1,2}\.\d\s+|\s+(19|20)\d{2}$"""),"") }.trim()
            if(title.isEmpty() || !seen.add(path.trimEnd('/'))) return@mapNotNull null
            val poster=listOf("data-src","data-original","src").firstNotNullOfOrNull { key ->
                img?.attr(key)?.takeIf { it.isNotBlank() }?.let { raw -> runCatching { URI(base+"/").resolve(raw).toASCIIString() }.getOrNull()?.takeIf(AdaptiveSourceRules::isPublicHttpUrl) }
            }
            val id=base+path
            if(path.startsWith("/film-")) Movie(id=id,title=title,poster=poster,providerName="GuardaFlix")
            else TvShow(id=id,title=title,poster=poster)
        }
    }
    fun counts(doc:Document) = Regex("""(?i)Stagione\s+(\d+)\s+(\d+)\s+Episod[io]""")
        .findAll(doc.text()).map { it.groupValues[1].toIntOrNull() to it.groupValues[2].toIntOrNull() }
        .mapNotNull { (s,n) -> if(s!=null && n!=null && s in 0..500 && n in 1..5000) s to n else null }.toMap()
    fun poster(doc:Document) = doc.selectFirst("meta[property=og:image]")?.attr("content")
        ?: doc.selectFirst("img[alt]")?.attr("src")
}
