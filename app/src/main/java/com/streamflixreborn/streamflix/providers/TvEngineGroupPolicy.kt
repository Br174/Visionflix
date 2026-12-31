package com.streamflixreborn.streamflix.providers

import java.net.URI
import com.google.gson.JsonParser

/** Exact profiles: independent provider catalogue, persisted endpoint namespace, and public feed. */
internal object TvEngineGroupPolicy {
    // LAB220 candidate: fixed Downloader publication uses the existing verified writer.
    // Publication policy aligned for the fixed LAB channel.
    enum class Mode { ORIGINAL, CINESEARCH }
    data class Endpoint(val engine: String, val url: String, val logo: String?)
    private val feedNames = linkedMapOf(
        "CB01" to "CB01",
        "StreamingCommunity" to "StreamingCommunity",
        "GuardaSerie" to "GuardaSerie",
        "CBUno" to "CBUno",
        "AltadefinizioneALT" to "AltadefinizioneALT",
        "Altadefinizione01" to "Altadefinizione01",
        "Eurostreaming" to "Eurostreaming",
        "AnimeWorld" to "AnimeWorld",
        "AnimeUnity" to "AnimeUnity",
        "AnimeSaturn" to "AnimeSaturn",
        "GuardaFlix" to "GuardaFlix",
        "Filmez" to "Filmez",
        "AnimeAV1" to "AnimeAV1",
        "AnimeNinja" to "Anime Online Ninja",
        "FrenchAnime" to "FrenchAnime",
        "FrenchManga" to "FrenchManga",
        "AniWorld" to "AniWorld",
        "AniKoto" to "Anikoto",
        "ToonItalia" to "ToonItalia",
        "FrembedS6" to "Frembed",
    )
    // Feed identifiers are not necessarily the actual native provider display names.
    private val italianEngines = setOf(
        "CB01", "StreamingCommunity", "GuardaSerie", "CBUno",
        "AltadefinizioneALT", "Altadefinizione01", "Eurostreaming",
        "AnimeWorld", "AnimeUnity", "AnimeSaturn", "GuardaFlix", "Filmez",
        "ToonItalia", "Pluto TV",
    )
    private val catalogueLanguages = linkedMapOf(
        "CB01" to "it", "StreamingCommunity" to "it", "GuardaSerie" to "it",
        "CBUno" to "it", "AltadefinizioneALT" to "it", "Altadefinizione01" to "it",
        "Eurostreaming" to "it", "AnimeWorld" to "it", "AnimeUnity" to "it",
        "AnimeSaturn" to "it", "GuardaFlix" to "it", "Filmez" to "it", "AnimeAV1" to "es",
        "Anime Online Ninja" to "es", "FrenchAnime" to "fr", "FrenchManga" to "fr",
        "AniWorld" to "de", "Anikoto" to "en", "ToonItalia" to "it", "Frembed" to "fr"
    )
    fun catalogueNames(): Set<String> = catalogueLanguages.keys
    fun feedLanguage(engine: String): String? = catalogueLanguages[engine]
    fun mode(tv: Boolean, raw: String?): Mode =
        if (tv && raw == Mode.CINESEARCH.name) Mode.CINESEARCH else Mode.ORIGINAL
    fun isVariant(name: String): Boolean = name == "CBUno" || name == "AltadefinizioneALT"
    fun active(mode: Mode, name: String, language: String, live: Boolean): Boolean =
        if (mode == Mode.ORIGINAL) !isVariant(name)
        else if (name !in italianEngines && !name.startsWith("TMDb (it)")) false
        else catalogueLanguages[name]?.equals(language, true) == true ||
            (language.equals("it", true) && (live || name.startsWith("TMDb (it)")))
    fun registrySuffix(mode: Mode): String = if (mode == Mode.ORIGINAL) "" else ".cinesearch"
    fun engineForFeed(id: String): String? = feedNames[id]

    /** Returns provider names sharing the same normalized base address. */
    fun duplicateEndpointGroups(entries: List<Endpoint>): Map<String, List<String>> =
        entries
            .groupBy { it.url.trim().trimEnd('/').lowercase() }
            .filterValues { it.size > 1 }
            .mapValues { (_, values) -> values.map { it.engine } }
    private fun https(raw: String): String? {
        val value = raw.trim()
        if (!AdaptiveSourceRules.isPublicHttpUrl(value)) return null
        return runCatching { URI(value) }.getOrNull()?.takeIf {
            it.scheme.equals("https", true) && it.userInfo == null
        }?.let { value.trimEnd('/') }
    }
    fun parseFeed(json: String): List<Endpoint> {
        val root = JsonParser.parseString(json).asJsonObject.getAsJsonObject("providers")
            ?: throw IllegalArgumentException("Invalid provider registry")
        val entries = feedNames.mapNotNull { (id, engine) ->
            val item = root.get(id)?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            fun field(key: String) = item.get(key)?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isString
            }?.asString.orEmpty()
            val endpoint = https(field("baseUrl")) ?: return@mapNotNull null
            val uri = URI(endpoint)
            if (!uri.path.isNullOrEmpty() || uri.query != null || uri.fragment != null) return@mapNotNull null
            Endpoint(engine, endpoint, https(field("logoUrl")))
        }.distinctBy { it.engine }
        return entries.filter { row ->
            val other = CbAddresses.other(row.engine) ?: return@filter true
            val peer = entries.firstOrNull { it.engine == other }?.url.orEmpty()
            CbAddresses.host(row.url) != CbAddresses.host(peer) &&
                CbAddresses.resolve(row.engine, row.url, peer) == row.url
        }
    }
}
