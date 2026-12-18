package com.streamflixreborn.streamflix.providers

import org.jsoup.nodes.Document
import java.net.URI
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

internal object Lab195Catalogue {
    fun queryPage(base: String, section: String, page: Int): String {
        require(page > 0)
        return base.trimEnd('/') + "/" + section.trim('/') + if (page == 1) "" else "?page=$page"
    }

    const val CARDS = "a[data-kind][data-title][href]"
    data class Card(val path: String, val title: String, val image: String?, val date: String?,
                    val score: Double?, val genres: List<String>, val series: Boolean)

    fun read(doc: Document, root: String, series: Boolean): List<Card> =
        doc.select(CARDS).mapNotNull { a ->
            val kind = a.attr("data-kind").lowercase()
            if (series && kind == "movie" || !series && kind !in setOf("movie","film")) return@mapNotNull null
            val title = a.attr("data-title").trim()
            val link = a.attr("href").trim()
            if (title.isBlank() || link.isBlank()) return@mapNotNull null
            val target = runCatching { URI(root).resolve(link) }.getOrNull() ?: return@mapNotNull null
            if (!AdaptiveSourceRules.matchesSameHost(root, target.toString()) ||
                target.rawPath.isNullOrBlank() || target.rawPath == "/") return@mapNotNull null
            val image = a.selectFirst("img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                ?.takeIf { it.isNotBlank() }?.let { runCatching { URI(root).resolve(it).toString() }.getOrNull() }
                ?.takeIf { AdaptiveSourceRules.isPublicHttpUrl(it) }
            val year = a.attr("data-year").toIntOrNull()?.takeIf { it in 1800..2100 }
            Card(target.rawPath + (target.rawQuery?.let { "?" + it } ?: ""), title, image,
                year?.let { "$it-01-01" }, a.attr("data-imdb").toDoubleOrNull()?.takeIf { it > 0 },
                a.attr("data-category").split('/').map { it.trim() }.filter { it.isNotEmpty() }, series)
        }.distinctBy { it.path }

    fun <T> rows(ids: List<String>, read: (List<String>) -> Flow<List<T>>): Flow<List<T>> =
        combine(ids.distinct().chunked(800).map(read)) { lists -> lists.toList().flatten() }

    data class Batch<T>(val additions: List<T>, val page: Int, val more: Boolean)
    suspend fun <T> next(after: Int, existing: Set<String>, key: (T) -> String,
                         visible: suspend (List<T>) -> List<T>, fetch: suspend (Int) -> List<T>): Batch<T> {
        var index = after
        val seen = hashSetOf<List<String>>()
        var repeated = 0
        var empty = 0
        while (index < Int.MAX_VALUE) {
            val raw = fetch(++index)
            val signature = raw.map(key)
            empty = if (raw.isEmpty()) empty + 1 else 0
            repeated = if (raw.isNotEmpty() && !seen.add(signature)) repeated + 1 else 0
            if (empty >= 2 || repeated >= 2) break
            val fresh = visible(raw).distinctBy(key).filterNot { key(it) in existing }
            if (fresh.isNotEmpty()) return Batch(fresh, index, true)
            kotlinx.coroutines.yield()
        }
        return Batch(emptyList(), index, false)
    }
}
