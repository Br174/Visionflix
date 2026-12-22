package com.streamflixreborn.streamflix.utils

/** Metadata only: language preference does not prove a feature film's audio. */
internal object ItalianTrailerPolicy {
    private val videoKey = Regex("^[A-Za-z0-9_-]{11}$")
    fun isItalian(video: TMDb3.Video): Boolean {
        if (video.iso639.equals("it",ignoreCase=true)) return true
        val name = video.name.orEmpty().lowercase(java.util.Locale.ITALIAN)
        if (name.contains("sottotitol") || name.contains("sub ita") || name.contains("sub-it")) return false
        return name.contains("trailer italiano") || name.contains("trailer in italiano") ||
            name.contains("trailer ufficiale italiano") || name.contains("doppiato in italiano")
    }

    fun select(videos: List<TMDb3.Video>?): String? = ordered(videos).firstOrNull()

    fun ordered(videos: List<TMDb3.Video>?): List<String> {
        val eligible = videos.orEmpty().filter {
            it.site == TMDb3.Video.VideoSite.YOUTUBE &&
                it.key?.let(videoKey::matches) == true &&
                (it.type == TMDb3.Video.VideoType.TRAILER || it.type == TMDb3.Video.VideoType.TEASER)
        }
        val selected = eligible.sortedWith(
            compareByDescending<TMDb3.Video> { isItalian(it) }
                .thenByDescending { it.type == TMDb3.Video.VideoType.TRAILER }
                .thenByDescending { it.publishedAt.orEmpty() }
        )
        return selected.mapNotNull { it.key?.let { key -> "https://www.youtube.com/watch?v=$key" } }.distinct()
    }
}
