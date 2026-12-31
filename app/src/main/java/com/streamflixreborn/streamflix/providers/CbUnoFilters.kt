package com.streamflixreborn.streamflix.providers

import java.net.URI
import java.util.Locale
import org.jsoup.nodes.Document
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow

internal object CbUnoFilters {
    data class Route(val kind: String, val url: String)
    data class Batch(val raw: List<AppAdapter.Item>, val remaining: AdvancedSearchFilters)
    fun key(text: String) = when (val v = text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")) {
        "statiuniti", "statiunitidamerica", "us", "usa" -> "usa"
        "regnounito", "granbretagna", "uk" -> "uk"
        "coreadelsud", "coreasud" -> "coreasud"
        "fantastico", "fantasy" -> "fantasy"
        "romance", "romantico", "sentimentale" -> "sentimentale"
        else -> v
    }

    fun routes(doc: Document, root: String): Map<Pair<String,String>,Route> {
        val out = mutableMapOf<Pair<String,String>,Route>()
        val base = URI(root.trimEnd('/') + "/")
        for (box in doc.select("select")) {
            val label = key(box.selectFirst("option")?.text().orEmpty() + box.attr("name") + box.attr("id"))
            val kind = when {
                "anno" in label || "year" in label -> "year"
                "paese" in label || "country" in label -> "country"
                "genere" in label || "genre" in label || "filmhdstreaming" in label -> "genre"
                else -> continue
            }
            for (opt in box.select("option[value]")) {
                val v = opt.attr("value").trim()
                if (v.isBlank() || v.startsWith("#") || v.all { it.isDigit() }) continue
                val uri = runCatching { base.resolve(v) }.getOrNull() ?: continue
                if (!uri.scheme.equals("https", true) || !uri.host.equals(base.host,true) ||
                    uri.userInfo != null || uri.port != base.port || uri.fragment != null ||
                    uri.path.isNullOrBlank() || uri.path == "/" || uri.query != null) continue
                out[kind to key(opt.text())] = Route(kind, uri.toString())
            }
        }
        return out
    }

    fun page(url: String, page: Int) = if (page <= 1) url else url.trimEnd('/') + "/page/$page/"

    fun select(routes: Map<Pair<String,String>,Route>, filters: AdvancedSearchFilters): Route? {
        if (filters.country != AdvancedSearchFilters.CountryFilter.ALL)
            routes["country" to key(filters.country.label)]?.let { return it }
        filters.year?.let { routes["year" to it.toString()]?.let { hit -> return hit } }
        return filters.effectiveGenres.singleOrNull()?.let { routes["genre" to key(it.label)] }
    }

    fun remaining(filters: AdvancedSearchFilters, route: Route?) = when (route?.kind) {
        "country" -> filters.copy(country=AdvancedSearchFilters.CountryFilter.ALL)
        "genre" -> filters.copy(genre=AdvancedSearchFilters.GenreFilter.ALL, genres=emptySet())
        "year" -> filters.copy(year=null)
        else -> filters
    }

    fun cards(doc: Document, series: Boolean?): List<AppAdapter.Item> {
        val facts = mutableMapOf<String,List<Genre>>()
        for (node in doc.select("article, .shortstory, .short, .movie-item, .th-item, .item-film, .card.mp-post, #dle-content > div")) {
            val a = node.selectFirst("h2 a[href], h3 a[href], .title a[href]") ?: continue
            val info = node.text().substringAfter(a.text()).trim()
            val tags = info.substringBefore("DURATA","").trim(' ', '-', '–', '—').split('/')
                .map { it.trim() }.filter { it.length in 2..32 && key(it) !in setOf("film","serietv") }
                .map { Genre(id=it,name=it) }
            if (tags.isNotEmpty()) facts[a.absUrl("href")] = tags
        }
        val raw = if (series == true) CbUnoPage.series(doc).ifEmpty { CBUnoProvider.items(doc,true).filterIsInstance<TvShow>() }
            else CBUnoProvider.items(doc,series)
        return raw.map { item ->
            when (item) {
                is Movie -> item.copy(genres=facts[item.id] ?: item.genres)
                is TvShow -> item.copy(genres=facts[item.id] ?: item.genres)
                else -> item
            }
        }
    }
}
