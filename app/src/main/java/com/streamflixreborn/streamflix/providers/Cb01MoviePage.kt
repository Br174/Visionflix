package com.streamflixreborn.streamflix.providers

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import retrofit2.HttpException

internal object Cb01MoviePage {
    private val formerHost = Regex("""cb01one\.[a-z]{2,24}""")

    fun resolve(root: String, raw: String): String? {
        val base = root.toHttpUrlOrNull() ?: return null
        val value = raw.trim()
        if (value.isBlank() || value.startsWith("#")) return null
        val link = base.resolve(value) ?: return null
        if (link.username.isNotEmpty() || link.password.isNotEmpty()) return null
        val host = link.host.removePrefix("www.")
        if (host != base.host.removePrefix("www.") && !formerHost.matches(host) &&
            host != "cb01official.uno") return null
        if (link.encodedPath == "/" && link.queryParameter("p")?.toLongOrNull() == null) return null
        return base.newBuilder().encodedPath(link.encodedPath)
            .encodedQuery(link.encodedQuery).fragment(null).build().toString()
    }

    private fun slug(url: String) = url.toHttpUrlOrNull()?.pathSegments
        ?.lastOrNull { it.isNotBlank() }.orEmpty().lowercase()

    fun replacement(root: String, failed: String, catalogue: Document): String? {
        val key = slug(failed)
        if (key.isBlank() || failed.toHttpUrlOrNull()?.queryParameter("p") != null) return null
        val matches = catalogue.select("h3.card-title a[href], h3.rpwe-title a[href]")
            .mapNotNull { resolve(root, it.attr("href")) }
            .filter { slug(it) == key }.distinct()
        return matches.singleOrNull()?.takeUnless { it == failed }
    }

    suspend fun load(root: String, raw: String, fetch: suspend (String) -> Document,
                     search: suspend (String) -> Document): Pair<String, Document> {
        val url = requireNotNull(resolve(root, raw)) { "Indirizzo scheda CB01 non valido" }
        try {
            return url to fetch(url)
        } catch (e: HttpException) {
            if (e.code() != 404) throw e
            val query = slug(url).replace('-', ' ').trim()
            if (query.isBlank()) throw e
            val fresh = replacement(root, url, search(query)) ?: throw e
            return fresh to fetch(fresh)
        }
    }
}
