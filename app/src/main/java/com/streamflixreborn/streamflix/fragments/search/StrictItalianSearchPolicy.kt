package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy

/** Unknown audio cannot be promoted to confirmed Italian; subtitles are not audio. */
internal object StrictItalianSearchPolicy {
    // A named catalogue entry with no endpoint denotes its original source.
    // Only unnamed local results refer to the current provider selection.
    fun evidenceEndpoint(explicitProvider: Boolean, endpoint: String?, currentSelection: String?): String =
        endpoint?.takeIf { it.isNotBlank() } ?: if (explicitProvider) "" else currentSelection.orEmpty()

    fun italianCatalogue(language: String?): Boolean =
        language.orEmpty().trim().lowercase(java.util.Locale.ROOT).replace('_','-')
            .substringBefore('-') in setOf("it", "ita")

    // TMDb supplies localized metadata only; it is not proof of playable Italian audio.
    fun italianMetadataCatalogue(metadataOnly: Boolean, language: String?, confirmedOnly: Boolean): Boolean =
        metadataOnly && italianCatalogue(language) && !confirmedOnly

    // TMDb is deliberately virtual: UserPreferences creates it from its
    // canonical name and it is not in Provider.providers. Only the local
    // metadata route may accept it; never count a poster as confirmed audio.
    fun localItalianMetadataCatalogue(name: String?, globalCatalogue: Boolean, confirmedOnly: Boolean): Boolean {
        if (globalCatalogue || confirmedOnly || name == null) return false
        if (!name.startsWith("TMDb (") || !name.endsWith(")")) return false
        return italianCatalogue(name.substring(6, name.length - 1))
    }

    // Only explicit edition declarations are proof of an original version.
    // A foreign audio code, the country or subtitle language alone is not proof.
    fun originalEdition(title: String, quality: String?): Boolean {
        val originalTag = Regex("""(?i)^(?:v[.]?\s*o[.]?(?:\s+sub\s*ita)?|vost(?:fr)?|vose|versione originale|audio originale|originale|original audio|original version|original language)$""")
        val tag = Regex("""\[([^\]]+)\]|\(([^)]+)\)""")
        val declarations = tag.findAll(title).map { it.groupValues[1].ifEmpty { it.groupValues[2] }.trim() }.toList()
        return (declarations + quality.orEmpty().trim()).any(originalTag::matches)
    }

    // The TMDb watch-provider API gives an information page for the requested
    // country, not a stream. Only open its HTTPS origin; never its arbitrary iframe.
    fun officialItalianWatchPage(link: String?): String? = runCatching {
        val candidate = link ?: return@runCatching null
        val uri = java.net.URI(candidate)
        candidate.takeIf {
            uri.scheme == "https" && uri.host in setOf("www.themoviedb.org", "themoviedb.org") &&
                uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
                uri.path.orEmpty().startsWith("/movie/") && uri.path.orEmpty().endsWith("/watch")
        }
    }.getOrNull()

    // LAB220 TV: unknown from a verified registered Italian source is allowed.
    // It is not marked confirmed and foreign-only evidence is always rejected.
    fun permitsItalianCatalogue(eligible: Boolean, evidence: Lab186AudioEvidencePolicy.Evidence): Boolean =
        eligible && evidence != Lab186AudioEvidencePolicy.Evidence.FOREIGN

    fun permitsOnDemand(evidence: Lab186AudioEvidencePolicy.Evidence, subtitleOnly: Boolean): Boolean =
        !subtitleOnly && evidence == Lab186AudioEvidencePolicy.Evidence.ITALIAN
}

