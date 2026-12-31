package com.streamflixreborn.streamflix.providers

internal object CbAddresses {
    const val ONE = "https://cb01one.live"
    const val UNO = "https://cb01vero.online"
    fun other(name: String): String? = when (name) {
        "CB01" -> "CBUno"
        "CBUno" -> "CB01"
        else -> null
    }
    fun host(url: String) = runCatching { java.net.URI(url.trim()).host?.lowercase()?.removePrefix("www.") }.getOrNull()
    fun resolve(name: String, url: String, peer: String): String {
        val fallback = if (name == "CB01") ONE else UNO
        val foreign = if (name == "CB01") UNO else ONE
        val h = host(url)
        return if (h == null || h == "cb01official.uno" || h == host(foreign) || h == host(peer)) fallback else url
    }
}
