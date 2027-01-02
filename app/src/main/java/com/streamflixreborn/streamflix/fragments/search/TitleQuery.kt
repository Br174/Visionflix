package com.streamflixreborn.streamflix.fragments.search

import java.text.Normalizer
import java.util.Locale

internal object TitleQuery {
    fun clean(value: String) = value.trim().replace(Regex("""\s+""")," ")
    fun fold(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT),Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""),"")
        .replace(Regex("""[^\p{L}\p{N}]+""")," ").trim()
    fun matches(title: String, query: String): Boolean {
        val key = fold(query)
        if (key.isEmpty()) return false
        val candidate = fold(title)
        return candidate.contains(key) || candidate.replace(" ","").contains(key.replace(" ",""))
    }
}
