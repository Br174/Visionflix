package com.streamflixreborn.streamflix.providers

import java.net.URI

internal object Lab194WebFeed {
    private val aliases = linkedMapOf(
        "streamingunity" to "StreamingCommunity",
        "streamingcommunity" to "StreamingCommunity",
        "cb01" to "CB01",
        "altadefinizione" to "Altadefinizione01",
        "guardoserie" to "GuardaSerie",
        "guardaserie" to "GuardaSerie",
        "guardaplay" to "GuardaFlix",
        "guardaflix" to "GuardaFlix",
        "animeworld" to "AnimeWorld",
        "animeunity" to "AnimeUnity",
        "animesaturn" to "AnimeSaturn",
    )

    fun chooseVerified(current: String?, verified: List<String>): String? =
        verified.firstOrNull { it.trimEnd('/') == current?.trimEnd('/') } ?: verified.firstOrNull()

    fun prioritize(saved: List<String>, preferred: String): List<String> {
        val page = preferred.replace("/raw/", "/")
        return listOf(preferred) + saved.filterNot {
            it.trimEnd('/') == preferred || it.trimEnd('/') == page
        }.distinct()
    }

    fun engine(url: String, explicit: String = ""): String {
        if (explicit.isNotBlank()) return aliases.entries.firstOrNull {
            explicit.equals(it.key, true) || explicit.equals(it.value, true)
        }?.value ?: explicit
        val host = runCatching { URI(url).host }.getOrNull().orEmpty().lowercase()
            .removePrefix("www.").substringBefore('.').replace("-", "")
        if (host == "eurostreamings") return "Eurostreaming Serie"
        if (host == "eurostreaming") return "Eurostreaming Archivio"
        return aliases.entries.firstOrNull { host.startsWith(it.key) }?.value ?: "Adaptive Cinema"
    }

    fun pastePage(html: String): List<String> {
        val doc = org.jsoup.Jsoup.parse(html)
        return doc.selectFirst("textarea#paste_code, textarea.textarea")?.let {
            lines(it.wholeText())
        }.orEmpty().ifEmpty { doc.select(".source ol li").map { it.text().trim() } }
    }

    fun lines(body: String): List<String> = body.removePrefix("\uFEFF").lineSequence()
        .map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.distinct().toList()

    // Only migrate a past list selection for this same named engine.
    fun replacement(name: String, old: String?, previous: Set<String>, current: List<String>): String? {
        if (old == null || name == "Adaptive Cinema" || old !in previous || old in current) return null
        return current.firstOrNull { engine(it) == name }
    }

    private fun euro(url: String): Boolean {
        val label = runCatching { URI(url).host }.getOrNull()?.lowercase()
            ?.removePrefix("www.")?.substringBefore('.') ?: return false
        return label == "eurostreaming" || label == "eurostreamings"
    }

    // Only selected list addresses reach this function. Manual settings are stored separately.
    fun successor(name: String, old: String, healthy: List<String>): String? {
        if (old in healthy) return null
        if (name == "Adaptive Cinema") return if (euro(old)) healthy.firstOrNull(::euro) else null
        if (engine(old) != name) return null
        return healthy.firstOrNull { engine(it) == name }
    }
}
