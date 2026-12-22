package com.streamflixreborn.streamflix.providers
import org.junit.Test
import okhttp3.*
import org.jsoup.Jsoup
import java.net.URI
import java.util.concurrent.TimeUnit

class Lab209ObservationTest {
    @Test fun inspectPublicPages() {
        if(System.getenv("GITHUB_REF_NAME")?.contains("lab209-")!=true) return
        val client=OkHttpClient.Builder().callTimeout(5,TimeUnit.SECONDS).followRedirects(false).build()
        fun inspect(url:String, follow:Boolean=false) {
            val host=URI(url).host
            try {
                client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    println("OBS $host HTTP ${r.code} type="+r.header("Content-Type")?.take(50)+" redirect="+r.header("Location")?.let{URI(url).resolve(it).host})
                    if(!r.isSuccessful || r.header("Content-Type")?.contains("html")!=true) return
                    val doc=Jsoup.parse(r.peekBody(800000).string(),url)
                    val icons=Lab209Logos.icons(doc)
                    println("OBS $host icons="+icons.size+" nativeSources="+doc.select("video[src],source[src]").size+" embeds="+doc.select("iframe").size)
                    if(host=="uprot.net") println("OBS relay declared="+Lab201Playback.relayLinks(doc,url).size)
                    if(follow) {
                        val row=ToonItaliaCatalog.rows(doc).firstOrNull { it.links.isNotEmpty() } ?: return
                        val link=row.links.first()
                        if(URI(link).host=="uprot.net" && URI(link).scheme=="https") inspect(link)
                    }
                }
            } catch(e:Exception) { println("OBS $host "+e.javaClass.simpleName) }
        }
        inspect("https://toonitalia.space/io-alla-tua-eta/",true)
        for(host in listOf("altadefinizionex.press","guardaseriex.my","www.guardaflix.org","eurostreamings.digital","eurostreaming.design","www.animeworld.ac","www.animesaturn.net","cb01one.today","streamingcommunityz.place"))
            inspect("https://"+host+"/")
    }
}
