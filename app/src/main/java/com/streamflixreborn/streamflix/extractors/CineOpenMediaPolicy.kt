package com.streamflixreborn.streamflix.extractors

import com.google.gson.JsonParser
import com.streamflixreborn.streamflix.providers.AdaptiveSourceRules
import org.jsoup.Jsoup
import java.net.URI

/** Only explicit, public video URLs. No login, human challenge, proxy or encrypted player handling. */
internal object CineOpenMediaPolicy {
    private val hosts = mapOf("turbovid.me" to "Turbovid", "deltabit.co" to "DeltaBit", "mload.cam" to "Loadm")
    fun engine(raw: String): String? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (!AdaptiveSourceRules.isPublicHttpUrl(raw) || !uri.scheme.equals("https", true) ||
            uri.userInfo != null || uri.port !in setOf(-1,443)) return null
        return hosts[uri.host?.lowercase()?.removePrefix("www.")]
    }
    private fun media(page: String, raw: String): String? {
        if (raw.isBlank()) return null
        val uri = runCatching { URI(page).resolve(raw.trim()) }.getOrNull() ?: return null
        val url = uri.toString()
        if (!uri.scheme.equals("https", true) || !AdaptiveSourceRules.isPublicHttpUrl(url) ||
            uri.userInfo != null || uri.port !in setOf(-1,443)) return null
        return url.takeIf { uri.path?.lowercase()?.let { p ->
            p.endsWith(".mp4") || p.endsWith(".m3u8") || p.endsWith(".webm")
        } == true }
    }
    fun source(page: String, html: String): String? {
        if (engine(page) == null || html.length > 512*1024) return null
        val doc = Jsoup.parse(html, page)
        if (doc.select("input[name=imhuman], input[type=password], .g-recaptcha, .h-captcha, .cf-turnstile, [data-sitekey], #challenge-form").isNotEmpty()) return null
        for (element in doc.select("video[src], video source[src]")) {
            media(page,element.attr("src"))?.let { return it }
        }
        for (script in doc.select("script[type=application/json]")) {
            val root = runCatching { JsonParser.parseString(script.data()).asJsonObject }.getOrNull() ?: continue
            val sources = root.get("sources")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            for (item in sources) {
                val value = when {
                    item.isJsonPrimitive && item.asJsonPrimitive.isString -> item.asString
                    item.isJsonObject -> {
                        val candidate = item.asJsonObject.get("file") ?: item.asJsonObject.get("src")
                        candidate?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
                    }
                    else -> ""
                }
                media(page,value)?.let { return it }
            }
        }
        return null
    }
}
