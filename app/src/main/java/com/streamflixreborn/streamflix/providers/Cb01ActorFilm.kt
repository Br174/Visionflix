package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.utils.DirectorCredits
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import java.text.Normalizer

internal object Cb01ActorFilm {
    fun applies(provider: String?, root: String?, id: String): Boolean =
        provider == "CB01" && root != null && appliesHost(root) &&
            DirectorCredits.catalogMovieId(id) != null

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
