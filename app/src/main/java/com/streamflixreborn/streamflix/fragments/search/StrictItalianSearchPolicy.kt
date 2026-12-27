package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy

/** Unknown audio cannot be promoted to confirmed Italian; subtitles are not audio. */
internal object StrictItalianSearchPolicy {
    // A named catalogue entry with no endpoint denotes its original source.
    // Only unnamed local results refer to the current provider selection.
    fun evidenceEndpoint(explicitProvider: Boolean, endpoint: String?, currentSelection: String?): String =
        endpoint?.takeIf { it.isNotBlank() } ?: if (explicitProvider) "" else currentSelection.orEmpty()

    fun permitsOnDemand(evidence: Lab186AudioEvidencePolicy.Evidence, subtitleOnly: Boolean): Boolean =
        !subtitleOnly && evidence == Lab186AudioEvidencePolicy.Evidence.ITALIAN
}
