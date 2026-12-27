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

    // LAB220 TV: unknown from a verified registered Italian source is allowed.
    // It is not marked confirmed and foreign-only evidence is always rejected.
    fun permitsItalianCatalogue(eligible: Boolean, evidence: Lab186AudioEvidencePolicy.Evidence): Boolean =
        eligible && evidence != Lab186AudioEvidencePolicy.Evidence.FOREIGN

    fun permitsOnDemand(evidence: Lab186AudioEvidencePolicy.Evidence, subtitleOnly: Boolean): Boolean =
        !subtitleOnly && evidence == Lab186AudioEvidencePolicy.Evidence.ITALIAN
}
