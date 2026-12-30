package com.streamflixreborn.streamflix.providers

/**
 * Authoritative mapping between the current CineSearch feed keys and the
 * independently implemented Vision provider engines.
 *
 * The feed currently exposes 20 distinct entries. They are intentionally kept
 * separate even when two engines belong to the same family or use similar
 * names, because their endpoints and extractors are different.
 */
object CineSearchProviderCatalog {
    data class Entry(
        val feedName: String,
        val providerName: String,
    )

    val entries: List<Entry> = listOf(
        Entry("CB01", "CB01"),
        Entry("StreamingCommunity", "StreamingCommunity"),
        Entry("GuardaSerie", "GuardaSerie"),
        Entry("CBUno", "CBUno"),
        Entry("AltadefinizioneALT", "AltadefinizioneALT"),
        Entry("Altadefinizione01", "Altadefinizione01"),
        Entry("Eurostreaming", "Eurostreaming"),
        Entry("AnimeWorld", "AnimeWorld"),
        Entry("AnimeUnity", "AnimeUnity"),
        Entry("AnimeSaturn", "AnimeSaturn"),
        Entry("GuardaFlix", "GuardaFlix"),
        Entry("Filmez", "Filmez"),
        Entry("AnimeAV1", "AnimeAV1"),
        Entry("AnimeNinja", "AnimeNinja"),
        Entry("FrenchAnime", "FrenchAnime"),
        Entry("FrenchManga", "FrenchManga"),
        Entry("AniWorld", "AniWorld"),
        Entry("AniKoto", "AniKoto"),
        Entry("ToonItalia", "ToonItalia"),
        Entry("FrembedS6", "Frembed"),
    )

    fun providers(): List<Provider> = entries
        .mapNotNull { entry -> Provider.findByName(entry.providerName) }
        .distinctBy { it.name }

    fun missingProviderNames(): List<String> = entries
        .filter { entry -> Provider.findByName(entry.providerName) == null }
        .map { it.feedName }
}
