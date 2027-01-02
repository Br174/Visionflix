package com.streamflixreborn.streamflix.fragments.search

import java.text.Normalizer
import java.util.Locale

internal object TitleQuery {
    fun clean(value: String) = value.trim().replace(Regex("""\s+""")," ")
    private val marks = Regex("""\p{M}+""")
    private val separators = Regex("""[^\p{L}\p{N}]+""")
    fun fold(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT),Normalizer.Form.NFD)
        .replace(marks,"")
        .replace(separators," ").trim()
    fun matches(title: String, query: String): Boolean {
        val key = fold(query)
        if (key.isEmpty()) return false
        val candidate = fold(title)
        return candidate.contains(key) || candidate.replace(" ","").contains(key.replace(" ",""))
    }

    private val concepts = listOf(
        "sale salino salina saline salsedine salato salata", "sale salire salita ascensione",
        "mare oceano spiaggia onde", "amore innamorati passione romantico",
        "guerra battaglia combattimento", "paura terrore incubo horror",
        "spazio universo galassia cosmo", "viaggio avventura esplorazione",
        "delitto omicidio crimine assassinio", "famiglia genitori figli",
        "natale natalizio natalizia", "magia mago strega incantesimo"
    ).map { it.split(' ').toSet() }

    fun useVocabulary(enabled: Boolean, query: String, explicitSort: Boolean) =
        enabled && query.isNotBlank() && !explicitSort

    // Never discard provider hits, including people and titles with no vocabulary match.
    fun <T> order(items: List<T>, query: String, vocabulary: Boolean,
                  score: (Ranker, T) -> Int): List<T> {
        if (!vocabulary || query.isBlank() || items.size < 2) return items
        val ranker = Ranker(query)
        return items.map { score(ranker, it) to it }.sortedBy { it.first }.map { it.second }
    }

    class Ranker(query: String) {
        private val key = fold(query)
        private val compact = key.replace(" ", "")
        private val related = concepts.filter { key in it }.flatten().toSet()
        fun score(title: String, overview: String? = null): Int {
            if (key.isEmpty()) return 5
            val name = fold(title)
            if (name == key) return 0
            if (" $name ".contains(" $key ")) return 1
            if (name.contains(key) || name.replace(" ", "").contains(compact)) return 2
            val words = name.split(' ')
            if (words.any { it in related }) return 3
            if (key.length >= 3 && !overview.isNullOrBlank()) {
                val summary = fold(overview)
                if (" $summary ".contains(" $key ") || summary.split(' ').any { it in related }) return 3
            }
            if (key.length >= 4 && words.any { near(it) }) return 4
            return 5
        }

        private fun near(word: String): Boolean {
            if (kotlin.math.abs(word.length - key.length) > 1) return false
            val a = if (word.length >= key.length) word else key
            val b = if (word.length >= key.length) key else word
            var i = 0
            while (i < b.length && a[i] == b[i]) i++
            return a.substring(i + 1) == b.substring(if (a.length == b.length) i + 1 else i)
        }
    }
}
