package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video

internal object Lab202Scope {
    fun automatic(tmdb: Boolean, language: String) = tmdb && language.substringBefore('-').equals("it",true)
    fun external(s: Video.Server) = s.id.startsWith("visionflix-fallback://") || s.id.startsWith("vv-addon:")
    fun allowed(servers: List<Video.Server>, externalOnly: Boolean) =
        servers.filter { external(it) == externalOnly }.distinctBy { it.id to it.src }

    suspend fun collect(externalOnly: Boolean, automatic: Boolean = false, native: suspend () -> List<Video.Server>,
                        others: suspend () -> List<Video.Server>): List<Video.Server> =
        if (externalOnly) allowed(others(),true) else allowed(native(),false) + if (automatic) allowed(others(),true) else emptyList()

    fun label(name: String, address: String?): String {
        val host = runCatching { java.net.URI(address.orEmpty()).host }.getOrNull()
        return if (host.isNullOrBlank()) name else "$name · $host"
    }
}
