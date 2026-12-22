package com.streamflixreborn.streamflix.providers

import org.junit.Test
import org.jsoup.Jsoup
import java.net.URI
import okhttp3.*
import java.util.concurrent.TimeUnit

/** Optional external observations. These are never assertions of playback success. */
class Lab208SiteObservationTest {
    @Test fun observeCatalogues() {
        if(System.getenv("GITHUB_REF_NAME")?.contains("lab208-")!=true) return
        val client=OkHttpClient.Builder().callTimeout(5,TimeUnit.SECONDS).followRedirects(false).build()
        fun inspect(url:String, followCard:Boolean=false) {
            val host=URI(url).host
            try {
                val req=Request.Builder().url(url).header("Accept","text/html,text/plain").build()
                val html=client.newCall(req).execute().use { r ->
                    println("OBS $host HTTP ${r.code} redirect=" + r.header("Location")?.let { URI(url).resolve(it).host })
                    if(!r.isSuccessful) return
                    r.peekBody(1600000).string()
                }
                if(host=="pastebin.com") {
                    val keys=Lab194WebFeed.lines(html).filter { it.startsWith("https://") }.map { Lab194WebFeed.engine(it) }
                    println("OBS feed entries="+keys.size+" engines="+keys.distinct())
                    return
                }
                val doc=Jsoup.parse(html,url)
                val cards=ToonItaliaCatalog.cards(doc)
                println("OBS $host articles="+doc.select("article").size+" anchors="+doc.select("a[href]").size+
                    " toonCards="+cards.size+" rows="+ToonItaliaCatalog.rows(doc).size+" tr="+doc.select("tr").size+
                    " alta="+Lab193EndpointPolicy.hasAltadefinizioneCards(doc)+" guarda="+doc.select(".ml-item,.post-lst li").size)
                if(followCard) cards.firstOrNull { URI(it.id).host==host }?.let { inspect(it.id) }
            } catch(e:Exception) { println("OBS $host "+e.javaClass.simpleName) }
        }
        inspect("https://pastebin.com/raw/KgQ4jTy6")
        inspect("https://toonitalia.xyz/",true)
        inspect("https://toonitalia.space/",true)
        inspect("https://toonitalia.space/io-alla-tua-eta/")
        inspect("https://guardaseriex.my/")
        inspect("https://altadefinizionex.press/")
        inspect("https://eurostreamings.digital/")
        inspect("https://eurostreaming.design/")
    }
}
