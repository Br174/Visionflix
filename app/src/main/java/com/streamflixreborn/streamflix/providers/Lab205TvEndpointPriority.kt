package com.streamflixreborn.streamflix.providers

internal object Lab205TvEndpointPriority {
    fun next(previous: String?, hasFeedEntry: Boolean, verifiedFeed: List<String>): String? =
        if (hasFeedEntry) verifiedFeed.firstOrNull() else previous
}
