package com.streamflixreborn.streamflix.utils

/** Metadata only: language preference does not prove a feature film's audio. */
internal object ItalianTrailerPolicy {
    private val videoKey = Regex("^[A-Za-z0-9_-]{11}$")
    fun select(videos: List<TMDb3.Video>?): String? {
        val eligible = videos.orEmpty().filter {
            it.site == TMDb3.Video.VideoSite.YOUTUBE &&
                it.key?.let(videoKey::matches) == true &&
                (it.type == TMDb3.Video.VideoType.TRAILER || it.type == TMDb3.Video.VideoType.TEASER)
        }
        val selected = eligible.sortedWith(
            compareByDescending<TMDb3.Video> { it.iso639.equals("it", ignoreCase = true) }
                .thenByDescending { it.type == TMDb3.Video.VideoType.TRAILER }
                .thenByDescending { it.publishedAt.orEmpty() }
        ).firstOrNull()
        return selected?.key?.let { "https://www.youtube.com/watch?v=$it" }
    }
}
