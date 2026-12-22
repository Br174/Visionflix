package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy

/** Unknown audio cannot be promoted to confirmed Italian; subtitles are not audio. */
internal object StrictItalianSearchPolicy {
    fun permitsOnDemand(evidence: Lab186AudioEvidencePolicy.Evidence, subtitleOnly: Boolean): Boolean =
        !subtitleOnly && evidence == Lab186AudioEvidencePolicy.Evidence.ITALIAN
}
