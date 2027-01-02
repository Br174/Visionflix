package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.utils.DirectorCredits
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import java.text.Normalizer

internal object Cb01ActorFilm {
    fun applies(provider: String?, root: String?, id: String): Boolean =
        enabled(provider, root) &&
            DirectorCredits.catalogMovieId(id) != null

    fun enabled(provider: String?, root: String?) =
        provider == "CB01" && root != null && appliesHost(root)

    fun metadataId(id: String): Int? =
        DirectorCredits.catalogMovieId(id) ?: DirectorCredits.directedMovieId(id)
        ?: id.trim().toIntOrNull()?.takeIf { it > 0 }

    class RecentPage(private val clock: () -> Long = { System.nanoTime() }) {
        private data class Entry(val root: String, val id: String, val time: Long, val page: Document)
        private var entry: Entry? = null

        @Synchronized fun remember(root: String, id: String, page: Document) {
            entry = Entry(root, id, clock(), page)
        }

        @Synchronized fun take(root: String, id: String): Document? {
            val current = entry ?: return null
            entry = null
            return current.page.takeIf { current.root == root && current.id == id &&
                clock() - current.time in 0L..90_000_000_000L }
        }
    }

    suspend fun page(root: String, id: String, title: String, date: String,
                     fetch: suspend (String) -> Document,
                     search: suspend (String) -> Document): Document {
        val link = if (metadataId(id) == null) Cb01MoviePage.resolve(root, id) else null
        if (link != null) {
            try {
                return Cb01MoviePage.load(root, link, fetch, search).second
            } catch (e: retrofit2.HttpException) {
                if (e.code() != 404 || title.isBlank()) throw e
                val result = find(root, title, date, search) ?: throw e
                if (result == link) throw e
                return fetch(result)
            }
        }
        val result = find(root, title, date, search)
            ?: throw NoSuchElementException("Film non identificato univocamente su CB01")
        return fetch(result)
    }

    private fun key(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    private val yearTag = Regex("""\(((?:19|20)\d{2})\)\s*$""")
    private val quality = Regex("""(?i)\[\s*hd(?:/3d)?\s*]""")

    suspend fun find(root: String, title: String, date: String,
                     search: suspend (String) -> Document): String? {
        if (!appliesHost(root) || key(title).isEmpty()) return null
        val year = date.take(4).toIntOrNull()?.takeIf { it in 1900..2099 } ?: return null
        val doc = search(title.trim())
        return doc.select("div.card.mp-post.horizontal h3.card-title a[href]")
            .mapNotNull { anchor ->
                val label = anchor.text().replace(quality, "").trim()
                val tag = yearTag.find(label) ?: return@mapNotNull null
                if (tag.groupValues[1].toInt() != year ||
                    key(label.substring(0, tag.range.first)) != key(title)) return@mapNotNull null
                val url = root.toHttpUrlOrNull()?.resolve(anchor.attr("href").trim())
                    ?: return@mapNotNull null
                if (!appliesHost(url.toString()) || url.encodedPath.startsWith("/serietv/"))
                    return@mapNotNull null
                Cb01MoviePage.resolve(root, url.toString())
            }.distinct().singleOrNull()
    }

    private fun appliesHost(root: String) =
        root.toHttpUrlOrNull()?.host?.removePrefix("www.") == "cb01one.space"
}
