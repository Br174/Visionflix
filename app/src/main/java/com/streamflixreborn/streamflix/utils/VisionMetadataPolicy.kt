package com.streamflixreborn.streamflix.utils

import java.text.Normalizer
import java.util.Locale

/** Never use a similar title alone to enrich a different film or series. */
internal object VisionMetadataPolicy {
    private fun normalized(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun sameTitle(sourceId: String?, metadataId: String?, sourceTitle: String,
                  metadataTitle: String, sourceYear: Int?, metadataYear: Int?): Boolean {
        val known = sourceId?.trim().orEmpty()
        if (known.isNotBlank()) return known.equals(metadataId?.trim(), ignoreCase = true)
        val a = normalized(sourceTitle)
        val b = normalized(metadataTitle)
        return a.isNotBlank() && a == b && sourceYear != null && metadataYear != null &&
            kotlin.math.abs(sourceYear - metadataYear) <= 1
    }
}
