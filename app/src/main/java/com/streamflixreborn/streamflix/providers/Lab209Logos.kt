package com.streamflixreborn.streamflix.providers

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.util.concurrent.TimeUnit

internal object Lab209Logos {
    private val slots=Semaphore(3)
    private val cache=java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<String>>>()
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(5,TimeUnit.SECONDS).build() }
    fun icons(doc:Document):List<String> = listOf(
        "header .logo img, img.custom-logo, img.site-logo, #logo img, img#logo, .site-branding img, img.logo",
        "link[rel~=apple-touch-icon]", "link[rel~=icon]", "meta[name=msapplication-TileImage]"
    ).flatMap { selector -> doc.select(selector).mapNotNull { tag ->
        listOf("data-src","src","href","content").firstNotNullOfOrNull { key ->
            tag.absUrl(key).takeIf { it.startsWith("https://") && AdaptiveSourceRules.isPublicHttpUrl(it) &&
                !it.substringBefore('?').endsWith(".ico",true) }
        }
    } }.distinct().take(6)
    suspend fun find(root:String):List<String> = withContext(Dispatchers.IO) {
        if(!root.startsWith("https://") || !AdaptiveSourceRules.isPublicHttpUrl(root)) return@withContext emptyList()
        slots.withPermit {
            cache[root]?.takeIf { System.currentTimeMillis()-it.first in 0L..600000L }?.let { return@withPermit it.second }
            val result=try {
                client.newCall(Request.Builder().url(root).build()).execute().use { r ->
                    if(r.isSuccessful) icons(Jsoup.parse(r.peekBody(650000L).string(),root)) else emptyList()
                }
            } catch(e:CancellationException) { throw e } catch(_:Exception) { emptyList<String>() }
            if(cache.size>100) cache.clear()
            cache[root]=System.currentTimeMillis() to result
            result
        }
    }
}
