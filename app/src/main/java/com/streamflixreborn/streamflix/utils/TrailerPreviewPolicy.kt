package com.streamflixreborn.streamflix.utils

import java.net.URI

internal object TrailerPreviewPolicy {
    const val ENABLED = "VISION_TRAILER_PREVIEW_ENABLED"
    const val AUDIO = "VISION_TRAILER_AUDIO_ENABLED"
    const val DELAY = "VISION_TRAILER_DELAY_MS"
    const val CAPTIONS = "VISION_TRAILER_CAPTIONS"
    const val NEXT = "VISION_TRAILER_NEXT"
    const val WIDE = "VISION_TRAILER_WIDE"
    const val POSTER_HEIGHT = "VISION_POSTER_HEIGHT"
    const val FEATURED_FADE_FRACTION = 0.46f
    const val MAX_TRAILER_CANDIDATES = 6
    // Never start the embedded player at the original single-card width.
    fun expansionReady(actualWidth: Int, expectedWidth: Int): Boolean =
        expectedWidth > 0 && actualWidth >= expectedWidth - 1

    // Official iframe API, applied on ready and again on PLAYING. Respect mute.
    fun officialAudioCommand(audioEnabled: Boolean): String =
        if (audioEnabled) "e.target.setVolume(100);e.target.unMute();" else "e.target.mute();"

    fun nativeAudioVolume(audioEnabled: Boolean, renderedFrame: Boolean, selectedAudio: Boolean): Float =
        if (audioEnabled && renderedFrame && selectedAudio) 1f else 0f
    fun cardType(base: String, genres: List<String>, genreIds: List<String>, live: Boolean = false): String {
        if (live) return "TV"
        val names = genres.map { it.trim().lowercase(java.util.Locale.ROOT) }
        return when {
            names.any { it == "anime" || it == "japanese animation" } -> "Anime"
            "16" in genreIds || names.any { it in setOf("animazione", "animation", "cartone", "cartoni", "cartoon", "cartoons", "cartoni animati") } -> "Cartone"
            else -> base
        }
    }
    fun cardLabel(type: String, year: String?): String = if (year.isNullOrBlank()) type else "$type · $year"
    fun delayMillis(value: Int): Long = ((value.coerceIn(1000,8000) + 250) / 500 * 500).toLong()
    fun posterHeight(value: Int): Int = value.coerceIn(200,280)
    fun featuredArtHeight(heroHeight: Int, overlap: Int): Int =
        heroHeight.coerceAtLeast(0) + overlap.coerceAtLeast(0)
    fun featuredVideoHeight(heroHeight: Int, anchorHeight: Int): Int =
        minOf(heroHeight, anchorHeight).coerceAtLeast(0)
    fun expandedWidth(cell: Int, gap: Int): Int = 3 * cell + 2 * gap.coerceAtLeast(0)
    fun previewLeft(left: Int, cell: Int, gap: Int, min: Int, max: Int): Int {
        val width = expandedWidth(cell,gap)
        val stride = cell + gap.coerceAtLeast(0)
        val lastStart = (max-width).coerceAtLeast(min)
        val target = when {
            left - min < 2 * stride && left + width <= max -> left
            max - (left+cell) < 2 * stride && left + cell - width >= min -> left + cell - width
            else -> left - stride
        }
        // Three cells regardless of number of titles; clamp only to screen bounds.
        return target.coerceIn(min,lastStart)
    }
    fun siblingOffset(siblingLeft: Int, anchorLeft: Int, anchorWidth: Int, expandedLeft: Int, expandedWidth: Int): Int = when {
        siblingLeft < anchorLeft -> (expandedLeft-anchorLeft).coerceAtMost(0)
        siblingLeft > anchorLeft -> (expandedLeft+expandedWidth-anchorLeft-anchorWidth).coerceAtLeast(0)
        else -> 0
    }
    fun verifiedTmdbId(provider: String?, id: String): Int? =
        id.toIntOrNull()?.takeIf { it > 0 && provider?.startsWith("TMDb (", ignoreCase = true) == true }

    fun trailerCandidates(ids: List<String>, fallback: String?): List<String> =
        (ids + listOfNotNull(fallback)).filter { it.matches(Regex("[A-Za-z0-9_-]{11}")) }.distinct().take(MAX_TRAILER_CANDIDATES)

    fun videoId(url: String?): String? {
        val uri = runCatching { URI(url ?: return null) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1) return null
        val id = when (uri.host?.lowercase()) {
            "youtu.be" -> uri.path.removePrefix("/")
            "youtube.com", "www.youtube.com", "m.youtube.com" -> when {
                uri.path == "/watch" -> uri.rawQuery?.split("&")?.firstOrNull { it.startsWith("v=") }?.substringAfter("=")
                uri.path.startsWith("/embed/") -> uri.path.removePrefix("/embed/")
                else -> null
            }
            else -> null
        }
        return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    }
}
