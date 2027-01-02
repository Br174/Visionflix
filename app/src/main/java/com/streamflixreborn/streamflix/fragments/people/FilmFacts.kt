package com.streamflixreborn.streamflix.fragments.people

import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject
import kotlinx.coroutines.*

internal data class FilmFacts(val awards: Set<String> = emptySet(), val foreign: Set<String> = emptySet(),
    val leads: Set<String> = emptySet(), val support: Set<String> = emptySet()) {
    companion object {
        // Only numeric catalogue IDs leave the app. No user text or provider URLs.
        suspend fun fetch(person: Int, credits: Map<String, ArtistCredit>) = withContext(Dispatchers.IO) {
            val awards = mutableSetOf<String>()
            val foreign = mutableSetOf<String>()
            val leads = mutableSetOf<String>()
            val support = mutableSetOf<String>()
            val keys = credits.mapNotNull { (k,c) -> c.tmdb?.let { k.first() to it } }.distinct()
            for (chunk in keys.chunked(60)) {
                ensureActive()
                val values = chunk.joinToString(" ") { (type,id) ->
                    val prop = if (type == 'm') "P4947" else "P4983"
                    "(wdt:$prop \"$id\" \"$type$id\")"
                }
                val query = """
                    SELECT DISTINCT ?key ?award ?foreign ?part WHERE {
                      VALUES (?prop ?id ?key) { $values }
                      ?work ?prop ?id .
                      OPTIONAL {
                        ?artist wdt:P4985 "$person" .
                        ?work p:P161 ?credit .
                        ?credit ps:P161 ?artist ; pq:P3831 ?part .
                        VALUES ?part { wd:Q1765879 wd:Q1416106 }
                      }
                      BIND(EXISTS { ?work wdt:P166 ?awardId . FILTER(isIRI(?awardId)) } AS ?award)
                      BIND(EXISTS {
                        ?person wdt:P4985 "$person" ; wdt:P27 ?citizenship .
                        ?work wdt:P495 ?country .
                        FILTER(isIRI(?citizenship) && isIRI(?country))
                        FILTER NOT EXISTS { ?person wdt:P27 ?common . ?work wdt:P495 ?common }
                      } AS ?foreign)
                    }
                """.trimIndent()
                val conn = URL("https://query.wikidata.org/sparql?format=json&query=" +
                    URLEncoder.encode(query,"UTF-8")).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 8500
                conn.setRequestProperty("User-Agent","VisionEvolution/1.0 (https://github.com/Br174/Visionflix)")
                val rows = try {
                    JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                        .getJSONObject("results").getJSONArray("bindings")
                } finally { conn.disconnect() }
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val key = row.getJSONObject("key").getString("value")
                    when (row.optJSONObject("part")?.optString("value")?.substringAfterLast('/')) {
                        "Q1765879" -> leads.add(key)
                        "Q1416106" -> support.add(key)
                    }
                    if (row.optJSONObject("award")?.optString("value") == "true") awards.add(key)
                    if (row.optJSONObject("foreign")?.optString("value") == "true") foreign.add(key)
                }
            }
            FilmFacts(awards, foreign, leads, support)
        }
    }
}
