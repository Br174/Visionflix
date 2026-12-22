package com.streamflixreborn.streamflix.providers

import android.util.Log
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class VavooProvider(override val language: String) : IptvProvider {

    companion object {
        private const val TAG = "VavooProvider"
        private const val CACHE_DURATION = 30 * 60 * 1000L
        private const val POSTER = "https://www.clipartmax.com/png/full/46-463028_television-images-clip-art.png"

        // Only the languages supported by the app
        private val LANG_CONFIG = mapOf(
            "de" to Triple("de", "DE", listOf("Germany", "GERMANY")),
            "it" to Triple("it", "IT", listOf("Italy")),
            "fr" to Triple("fr", "FR", listOf("France", "France Sport")),
            "es" to Triple("es", "ES", listOf("Spain")),
            "pl" to Triple("pl", "PL", listOf("Poland"))
        )

        private val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    override val baseUrl: String = "https://vavoo.to"

    private val CATALOG_URL = "$baseUrl/mediahubmx-catalog.json"
    private val RESOLVE_URL = "$baseUrl/mediahubmx-resolve.json"

    // Cache for home categories per language to avoid instant re-fetching
    private val homeCache = java.util.concurrent.ConcurrentHashMap<String, List<VavooChannel>>()
    private val cacheTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()
    
    // Cache to temporarily map channel IDs to their names when found via search/genres
    private val channelLinks = java.util.concurrent.ConcurrentHashMap<String,String>()
    private val searchCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    data class VavooChannel(
        val id: String,
        val name: String,
        val url: String
    )

    // Config for this instance
    private val config = LANG_CONFIG[language] ?: LANG_CONFIG["de"]!!

    override val name: String = "Vavoo ${config.third.first()} Live TV"
    override val logo: String = "$baseUrl/assets/favicon-Djqjt9PL.ico"

    private val primaryGroups: List<String> = config.third

    private val live = Lab206Live(client,baseUrl,config.first,config.second)
    private data class CachedPage(val time:Long,val result:Pair<List<VavooChannel>,Int?>)
    private val pages = java.util.concurrent.ConcurrentHashMap<Triple<String,String,Int?>,CachedPage>()
    private fun channels(query:String,group:String,page:Int) = Lab206Live.page<VavooChannel>(page) { cursor ->
        val key=Triple(query,group,cursor)
        pages[key]?.takeIf { System.currentTimeMillis()-it.time in 0L..300000L }?.result
            ?: fetchChannels(query,group,cursor).also {
                if(pages.size>=96) pages.clear()
                if(it.first.isNotEmpty()) pages[key]=CachedPage(System.currentTimeMillis(),it)
            }
    }
    private fun fetchChannels(search: String, group: String, cursor: Int? = null): Pair<List<VavooChannel>, Int?> {
        val filterObj = JSONObject().apply {
            put("group", group)
        }
        val body = JSONObject().apply {
            put("language", config.first)
            put("region", config.second)
            put("catalogId", "iptv")
            put("id", "")
            put("adult", false)
            put("search", search)
            put("sort", "name")
            put("filter", filterObj)
            if (cursor != null) put("cursor", cursor) else put("cursor", JSONObject.NULL)
        }.toString()

        return try {
            val request = Request.Builder()
                .url(CATALOG_URL)
                .post(body.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Origin", baseUrl)
                .header("Referer", "$baseUrl/")
                .build()

            val json = live.catalog(search,group,cursor)?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()?.takeIf { it.optJSONArray("items")!=null }
            } ?: client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw java.io.IOException("Vavoo HTTP " + response.code)
                JSONObject(response.body?.string() ?: return Pair(emptyList(),null))
            }
            val items = json.optJSONArray("items") ?: return Pair(emptyList(), null)
            val nextCursor = if (json.isNull("nextCursor")) null else json.optInt("nextCursor")

            val channels = (0 until items.length()).mapNotNull { i ->
                val item = items.optJSONObject(i) ?: return@mapNotNull null
                val url = item.optString("url").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = item.optString("name").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                VavooChannel(
                    id = item.optJSONObject("ids")?.optString("id")?.takeIf { it.isNotBlank() && it!="null" } ?: item.optString("id").takeIf { it.isNotBlank() && it!="null" } ?: url,
                    name = name,
                    url = url
                )
            }
            channels.forEach { channelLinks[it.id] = it.url }
            Pair(channels, nextCursor)
        } catch (e: Exception) {
            if (e is java.io.IOException) throw e
            Log.e(TAG, "Error fetching channels (search='$search', group='$group'): ${e.message}")
            Pair(emptyList(), null)
        }
    }

    private fun loadHomeGroupChannels(group: String): List<VavooChannel> {
        val now = System.currentTimeMillis()
        val cached = homeCache[group]
        if (cached != null && (now - (cacheTimestamps[group] ?: 0)) < CACHE_DURATION) {
            return cached
        }
        val channels = channels("",group,1)
        if (channels.isNotEmpty()) {
            homeCache[group] = channels
            cacheTimestamps[group] = now
        }
        return channels
    }

    data class ResolvedChannel(val name: String, val url: String)

    private fun resolveChannel(vavooUrl: String): ResolvedChannel? {
        val body = JSONObject().apply {
            put("language", config.first)
            put("region", config.second)
            put("url", vavooUrl)
        }.toString()
        return try {
            val request = Request.Builder()
                .url(RESOLVE_URL)
                .post(body.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Origin", baseUrl)
                .header("Referer", "$baseUrl/")
                .build()
            live.resolve(vavooUrl)?.let { return ResolvedChannel(it.first,it.second) }
            val raw = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw java.io.IOException("Vavoo HTTP " + response.code)
                response.body?.string() ?: return null
            }
            Lab206Live.resolved(raw)?.let { ResolvedChannel(it.first,it.second) }
        } catch (e: Exception) {
            if (e is java.io.IOException) throw e
            Log.e(TAG, "Resolve error for $vavooUrl: ${e.message}")
            null
        }
    }

    override suspend fun getHome(): List<Category> {
        val categories = primaryGroups.map { group ->
            val channels = loadHomeGroupChannels(group)
            Category(
                name = "Vavoo $group Live TV",
                list = channels.map { ch ->
                    TvShow(id = ch.id, title = ch.name, poster = POSTER, banner = POSTER)
                }
            )
        }.filter { it.list.isNotEmpty() }
        if (categories.isEmpty()) throw java.io.IOException("$name · Catalogo canali non disponibile")
        return categories
    }

    override suspend fun search(query: String, page: Int): List<AppAdapter.Item> {
        val channels = primaryGroups.flatMap { group -> channels(query,group,page) }
        return channels.map { ch ->
            searchCache[ch.id] = ch.name
            TvShow(id = ch.id, title = ch.name, poster = POSTER)
        }
    }

    override suspend fun getMovies(page: Int): List<Movie> = emptyList()

    override suspend fun getTvShows(page: Int): List<TvShow> {
        val channels = primaryGroups.flatMap { group -> channels("",group,page) }
        return channels.map { ch ->
            searchCache[ch.id] = ch.name
            TvShow(id = ch.id, title = ch.name, poster = POSTER)
        }
    }

    override suspend fun getMovie(id: String): Movie = Movie(id = id, title = "Live", poster = "")

    override suspend fun getTvShow(id: String): TvShow {
        // 1. Try in-memory caches first (fast path)
        var cachedName: String? = null
        for (group in primaryGroups) {
            val found = homeCache[group]?.find { it.id == id }
            if (found != null) {
                cachedName = found.name
                break
            }
        }
        if (cachedName == null) {
            cachedName = searchCache[id]
        }

        // 2. If not found (e.g. after app restart), call the resolve API:
        //    the response contains the real channel name on the "name" field
        val title = cachedName ?: run {
            val vavooUrl = Lab204Catalog.channelUrl(baseUrl,id,channelLinks[id])
            val resolved = resolveChannel(vavooUrl)
            if (resolved != null && resolved.name.isNotEmpty()) {
                searchCache[id] = resolved.name
                resolved.name
            } else {
                id
            }
        }

        return TvShow(
            id = id,
            title = title,
            poster = POSTER,
            banner = POSTER,
            overview = "Vavoo Live IPTV Stream",
            seasons = listOf(Season(id = id, number = 1, title = "Watch"))
        )
    }

    override suspend fun getEpisodesBySeason(seasonId: String): List<Episode> {
        return listOf(Episode(id = seasonId, number = 1, title = "Watch Now", season = null))
    }

    override suspend fun getGenre(id: String, page: Int): Genre {
        val channels = primaryGroups.flatMap { group -> channels(id,group,page) }
        val tvShows = channels.map { ch ->
            searchCache[ch.id] = ch.name
            TvShow(id = ch.id, title = ch.name, poster = POSTER)
        }
        return Genre(id = id, name = id, shows = tvShows)
    }

    override suspend fun getPeople(id: String, page: Int): People {
        return People(id = id, name = "Vavoo", image = logo, biography = "", birthday = "", deathday = "", placeOfBirth = "")
    }

    override suspend fun getServers(id: String, videoType: Video.Type): List<Video.Server> {
        return listOf(Video.Server(id = id, name = "Vavoo"))
    }

    override suspend fun getVideo(server: Video.Server): Video {
        val vavooUrl = Lab204Catalog.channelUrl(baseUrl,server.id,channelLinks[server.id])
        val resolved = resolveChannel(vavooUrl)
            ?: throw Exception("Vavoo: could not resolve stream URL for $vavooUrl")
        return Video(source = resolved.url, subtitles = emptyList())
    }
}

