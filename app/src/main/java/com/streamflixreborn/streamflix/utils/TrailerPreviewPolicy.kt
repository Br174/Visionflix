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
    fun delayMillis(value: Int): Long = ((value.coerceIn(1000,8000) + 250) / 500 * 500).toLong()
    fun posterHeight(value: Int): Int = value.coerceIn(200,280)
    fun expandedWidth(cell: Int, gap: Int): Int = 3 * cell + 2 * gap.coerceAtLeast(0)
    fun previewLeft(left: Int, cell: Int, gap: Int, min: Int, max: Int): Int {
        val width = expandedWidth(cell,gap)
        return if (left + width <= max) left else (left + cell - width).coerceIn(min,(max-width).coerceAtLeast(min))
    }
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
