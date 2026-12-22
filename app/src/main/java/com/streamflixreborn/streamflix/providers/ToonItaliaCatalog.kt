package com.streamflixreborn.streamflix.providers

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

internal object ToonItaliaCatalog {
    const val root="https://toonitalia.xyz"
    const val alternate="https://toonitalia.space"
    fun index(doc:Document) = doc.title().contains("toonitalia",true) && cards(doc).isNotEmpty()
    fun valid(link:String):Boolean = runCatching {
        val u=URI(link)
        u.scheme=="https" && u.host.lowercase().removePrefix("www.") in setOf("toonitalia.xyz","toonitalia.space") &&
            u.userInfo==null && u.port in listOf(-1,443)
    }.getOrDefault(false)
    data class Card(val id:String,val title:String,val image:String?)
    data class Row(val season:Int,val number:Int,val links:List<String>)
    private val code=Regex("""(?i)(?<!\d)(?:s\s*)?(\d{1,3})\s*[xe]\s*(\d{1,4})(?!\d)""")
    private val season=Regex("""(?i)stagione\s*(\d{1,3})""")
    private val episode=Regex("""(?i)(?:episodio|puntata|ep\.?)\s*(\d{1,4})""")
    private val skip=Regex("""(?i)scarica|download|torrent|sub[\s.-]*ita""")
    fun image(scope:Element):String? = scope.select("img").firstNotNullOfOrNull { img ->
        listOf("data-src","data-lazy-src","data-original","src").firstNotNullOfOrNull {
            img.absUrl(it).takeIf(AdaptiveSourceRules::isPublicHttpUrl)
        }
    }
    fun cards(doc:Document):List<Card> = doc.select("article h2 a[href],.entry-title a[href],h2 a[href],h3 a[rel=bookmark],article a[rel=bookmark],article h1 a[href],.wp-block-post-title a[href]").mapNotNull { a ->
        val id=a.absUrl("href").substringBefore('#')
        val title=a.text().trim()
        if(!valid(id) || URI(id).path.trim('/').isBlank() || title.isBlank() || skip.containsMatchIn(title)) return@mapNotNull null
        Card(id,title,image(a.closest("article") ?: a.parent() ?: a))
    }.distinctBy { it.id }

    fun rows(doc:Document):List<Row> {
        val result=mutableListOf<Row>()
        var current=0
        for(tr in doc.select("tr, .entry-content p:has(a[href]), .entry-content li:has(a[href])")) {
            if(tr.tagName()!="tr" && tr.closest("table")!=null) continue
            val text=tr.text()
            season.find(text)?.let { current=it.groupValues[1].toInt() }
            val first=tr.selectFirst("td,th")?.text() ?: text
            val match=code.find(first) ?: code.find(text)
            val s=match?.groupValues?.get(1)?.toInt() ?: current
            val n=match?.groupValues?.get(2)?.toInt() ?: episode.find(first)?.groupValues?.get(1)?.toIntOrNull()
                ?: if(s>0) first.trim().toIntOrNull() ?: continue else 0
            if(s==0 && n>0) continue
            val links=tr.select("a[href]").mapNotNull { a ->
                val label=a.text()+" "+a.attr("title")
                if(skip.containsMatchIn(label) || a.hasAttr("download")) return@mapNotNull null
                val link=a.absUrl("href")
                if(!AdaptiveSourceRules.isPublicHttpUrl(link)) return@mapNotNull null
                val host=URI(link).host.lowercase().removePrefix("www.").substringBefore('.')
                link.takeIf { Lab201Playback.direct(it) || Lab201Playback.bridge(it)!=null ||
                    host in setOf("maxstream","mixdrop","supervideo","streamtape") }
            }.distinct()
            if(links.isNotEmpty() || (s>0 && n>0)) result.add(Row(s,n,links))
        }
        return result
    }
    fun select(rows:List<Row>,s:Int,n:Int)=rows.filter { it.season==s && it.number==n }.flatMap { it.links }.distinct()
}
