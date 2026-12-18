package com.streamflixreborn.streamflix.providers

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.DnsResolver
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.*

internal object Lab200Sources {
    private val addons = setOf("icv-api.vercel.app","toastflix.stremio-italia.eu","i5hs.k9vo.com")
    private val indexes = setOf("1337x.to","rargb.to")
    private fun host(url: String) = runCatching { URI(url).host.lowercase().removePrefix("www.") }.getOrNull()
    fun nonHtml(url: String) = host(url) in addons || host(url) in indexes
    private val client by lazy { OkHttpClient.Builder().dns(DnsResolver.doh).followRedirects(false)
        .followSslRedirects(false).callTimeout(5,TimeUnit.SECONDS).build() }
    private fun json(url: String): String {
        val req = Request.Builder().url(url).header("Accept","application/json").build()
        return client.newCall(req).execute().use { if (it.isSuccessful) it.peekBody(1048576L).string() else "" }
    }
    fun declares(body: String, kind: String): Boolean = runCatching {
        val obj = JsonParser.parseString(body).asJsonObject
        val config = obj.getAsJsonObject("behaviorHints")
        val enabled = config?.get("configurationRequired")?.asBoolean != true
        enabled && obj.getAsJsonArray("types").any { it.asString == kind } &&
            obj.getAsJsonArray("resources").any { r ->
                if (r.isJsonPrimitive) r.asString == "stream" else {
                    val spec = r.asJsonObject
                    spec.get("name")?.asString == "stream" &&
                        spec.getAsJsonArray("types")?.none { it.asString == kind } != true &&
                        spec.getAsJsonArray("idPrefixes")?.none { it.asString == "tt" } != true
                }
            }
    }.getOrDefault(false)

    fun direct(body: String): List<String> = runCatching {
        JsonParser.parseString(body).asJsonObject.getAsJsonArray("streams").mapNotNull { item ->
            val url = item.takeIf { it.isJsonObject }?.asJsonObject?.get("url")?.takeIf { it.isJsonPrimitive }?.asString
                ?: return@mapNotNull null
            val path = runCatching { URI(url).path.lowercase() }.getOrNull() ?: return@mapNotNull null
            url.takeIf { url.startsWith("https://") && AdaptiveSourceRules.isPublicHttpUrl(url) &&
                (path.endsWith(".m3u8") || path.endsWith(".mp4") || path.endsWith(".mpd")) }
        }.distinct()
    }.getOrDefault(emptyList())

    private val manifests = java.util.concurrent.ConcurrentHashMap<String,String>()
    suspend fun refresh(entries: List<String>) = coroutineScope {
        val roots = entries.mapNotNull { host(it) }.filter { it in addons }.distinct()
        val fresh = roots.map { h -> async(Dispatchers.IO) {
            val body = runCatching { json("https://$h/manifest.json") }.getOrDefault("")
            h to body
        } }.awaitAll().filter { declares(it.second,"movie") || declares(it.second,"series") }.toMap()
        manifests.keys.retainAll(fresh.keys)
        manifests.putAll(fresh)
    }

    suspend fun servers(type: Video.Type): List<Video.Server> = coroutineScope {
        val kind = if (type is Video.Type.Movie) "movie" else "series"
        val imdb = when(type) {
            is Video.Type.Movie -> type.imdbId
            is Video.Type.Episode -> type.tvShow.imdbId
        }?.removePrefix("tt") ?: return@coroutineScope emptyList()
        if (!imdb.matches(Regex("[0-9]{5,12}"))) return@coroutineScope emptyList()
        val key = "tt"+imdb+if (type is Video.Type.Episode) ":"+type.season.number+":"+type.number else ""
        manifests.entries.filter { declares(it.value,kind) }.map { (h,_) -> async(Dispatchers.IO) {
            val data = runCatching { json("https://$h/stream/$kind/$key.json") }.getOrDefault("")
            direct(data).mapIndexed { i,url -> Video.Server("vv-addon:$h:$i","$h · "+(i+1),url) }
        } }.awaitAll().flatten().distinctBy { it.src }
    }

    fun <T> next(servers: List<T>, failed: T?, tried: Set<T>): T? {
        val at = servers.indexOfFirst { it == failed }
        return (servers.drop(at+1) + servers.take((at+1).coerceAtLeast(0))).firstOrNull { it != failed && it !in tried }
    }

    fun sample(bytes: ByteArray): Boolean {
        val head = bytes.take(32).toByteArray().toString(Charsets.ISO_8859_1)
        return head.startsWith("#EXTM3U") || head.drop(4).startsWith("ftyp") ||
            (bytes.size>188 && bytes[0]==0x47.toByte() && bytes[188]==0x47.toByte())
    }

    fun media(video: Video): Boolean {
        if (!AdaptiveSourceRules.isPublicHttpUrl(video.source)) return false
        val request = Request.Builder().url(video.source)
        video.headers.orEmpty().forEach { (k,v) -> request.header(k,v) }
        return client.newCall(request.build()).execute().use { r ->
            if (!r.isSuccessful) return@use false
            val bytes = r.peekBody(32768L).bytes()
            sample(bytes) && (!bytes.toString(Charsets.ISO_8859_1).startsWith("#EXTM3U") ||
                bytes.toString(Charsets.UTF_8).lineSequence().any { it.startsWith("#EXTINF:") || it.startsWith("#EXT-X-STREAM-INF:") })
        }
    }
}
