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
        "Eurostreaming" to "Eurostreaming Serie",
        "AnimeWorld" to "AnimeWorld",
        "AnimeUnity" to "AnimeUnity",
        "AnimeSaturn" to "AnimeSaturn",
        "GuardaFlix" to "GuardaFlix",
        "Filmez" to "Filmez",
        "AnimeAV1" to "AnimeAV1",
        "AnimeNinja" to "AnimeNinja",
        "FrenchAnime" to "FrenchAnime",
        "FrenchManga" to "FrenchManga",
        "AniWorld" to "AniWorld",
        "AniKoto" to "AniKoto",
        "ToonItalia" to "ToonItalia",
        "FrembedS6" to "FrembedS6",
    )
    private val names = feedNames.values.toSet() + "Eurostreaming"
    fun mode(tv: Boolean, raw: String?): Mode =
        if (tv && raw == Mode.CINESEARCH.name) Mode.CINESEARCH else Mode.ORIGINAL
    fun isVariant(name: String): Boolean = name == "CBUno" || name == "AltadefinizioneALT"
    fun active(mode: Mode, name: String, language: String, live: Boolean): Boolean =
        if (mode == Mode.ORIGINAL) !isVariant(name)
        else language.equals("it", true) && (live || name in names || name.startsWith("CineSearch ·") || name.startsWith("TMDb (it)"))
    fun registrySuffix(mode: Mode): String = if (mode == Mode.ORIGINAL) "" else ".cinesearch"
    fun engineForFeed(id: String): String? = feedNames[id]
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
        return feedNames.mapNotNull { (id, engine) ->
            val item = root.get(id)?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            fun field(key: String) = item.get(key)?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isString
            }?.asString.orEmpty()
            val endpoint = https(field("baseUrl")) ?: return@mapNotNull null
            val uri = URI(endpoint)
            if (!uri.path.isNullOrEmpty() || uri.query != null || uri.fragment != null) return@mapNotNull null
            Endpoint(engine, endpoint, https(field("logoUrl")))
        }.distinctBy { it.engine }
    }
}
