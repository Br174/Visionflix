package com.streamflixreborn.streamflix.providers

import java.net.URI

internal object SearchAddressPolicy {
    // Only accept a verified root redirect within the selected source.
    fun choose(start: String, final: String?, trusted: Set<String>): String {
        if (final.isNullOrBlank() || start == final) return start
        return runCatching {
            val a = URI(start)
            val b = URI(final)
            fun root(uri: URI) = uri.path.orEmpty() in setOf("", "/") &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                uri.port in setOf(-1, 443) && !uri.host.isNullOrBlank()
            if (!root(a) || !root(b) || b.scheme != "https") return start
            val same = a.host.lowercase().removePrefix("www.") == b.host.lowercase().removePrefix("www.")
            if (same || final in trusted) final else start
        }.getOrDefault(start)
    }
}
