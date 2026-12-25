package com.streamflixreborn.streamflix.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** Metadata only: language preference does not prove a feature film's audio. */
internal object ItalianTrailerPolicy {
    private val videoKey = Regex("^[A-Za-z0-9_-]{11}$")
    fun isItalian(video: TMDb3.Video): Boolean {
        val name = video.name.orEmpty().lowercase(java.util.Locale.ITALIAN)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        // Explicit subtitle/CC labels are never evidence of Italian audio, even
        // if the locale returned by the catalog is Italian.
        if (name.contains("sottotitol") ||
            Regex("\\b(?:sub|subs|subtitle|subtitles|subtitled|cc)\\b").containsMatchIn(name)) return false
        if (video.iso639.equals("it",ignoreCase=true)) return true
        return name.contains("trailer italiano") || name.contains("trailer in italiano") ||
            name.contains("trailer in lingua italiana") || name.contains("trailer ufficiale italiano") ||
            name.contains("versione italiana") || name.contains("doppiato in italiano") ||
            Regex("\\b(?:trailer|teaser)(?: ufficiale)? ita\\b|\\bitalian (?:trailer|teaser)\\b").containsMatchIn(name)
    }

    private fun languageRank(video: TMDb3.Video): Int = when {
        isItalian(video) -> 2
        video.iso639.equals("en", ignoreCase=true) -> 1
        else -> 0
    }

    private fun orderedVideos(videos: List<TMDb3.Video>?): List<TMDb3.Video> =
        videos.orEmpty().filter {
            it.site == TMDb3.Video.VideoSite.YOUTUBE &&
                it.key?.let(videoKey::matches) == true &&
                (it.type == TMDb3.Video.VideoType.TRAILER || it.type == TMDb3.Video.VideoType.TEASER)
        }.sortedWith(
            compareByDescending<TMDb3.Video> { languageRank(it) }
                .thenByDescending { it.type == TMDb3.Video.VideoType.TRAILER }
                .thenByDescending { it.publishedAt.orEmpty() }
        ).distinctBy { it.key }

    private fun url(video: TMDb3.Video) = "https://www.youtube.com/watch?v=${video.key}"

    fun select(videos: List<TMDb3.Video>?): String? = ordered(videos).firstOrNull()
    fun ordered(videos: List<TMDb3.Video>?): List<String> = orderedVideos(videos).map(::url)

    fun previewOrdered(videos: List<TMDb3.Video>): List<String> {
        val sorted = orderedVideos(videos)
        val max = TrailerPreviewPolicy.MAX_TRAILER_CANDIDATES
        val selected = sorted.take(max).toMutableList()
        // Reserve one other-language fallback only if the capacity is not entirely
        // Italian. Try English first, but don't discard all alternatives to English.
        if (selected.size == max && selected.none { languageRank(it) == 0 } &&
            selected.any { languageRank(it) == 1 }) {
            sorted.firstOrNull { languageRank(it) == 0 }?.let { selected[selected.lastIndex] = it }
        }
        return selected.map(::url)
    }

    private fun originalLocale(original: String?): String? =
        when (original?.lowercase(java.util.Locale.ROOT)) {
            "ja" -> "ja-JP"; "ko" -> "ko-KR"; "fr" -> "fr-FR"; "es" -> "es-ES"
            "de" -> "de-DE"; "zh" -> "zh-CN"; "pt" -> "pt-BR"
            else -> original?.lowercase(java.util.Locale.ROOT)?.takeIf { it.matches(Regex("^[a-z]{2}$")) }
        }?.takeUnless { it in setOf("it","en","it-IT","en-US") }

    /** Fetch only provider metadata for the exact TMDb identity; no media requests. */
    suspend fun collectPreview(candidates: List<TMDb3.Video>, loadOriginalLanguage: suspend () -> String?,
                               load: suspend (String) -> List<TMDb3.Video>): List<String> {
        suspend fun safeLoad(timeout: Long, block: suspend () -> List<TMDb3.Video>): List<TMDb3.Video> =
            try { withTimeoutOrNull(timeout) { block() }.orEmpty() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }

        return coroutineScope {
            // Metadata only: requests are independent. Ranking intentionally waits
            // for the Italian attempt; foreign responses never take precedence.
            val italian = async { safeLoad(4000L) { load("it-IT") } }
            val english = async { safeLoad(4000L) { load("en-US") } }
            val original = async { safeLoad(4000L) {
                val locale = originalLocale(loadOriginalLanguage())
                if (locale == null) emptyList() else load(locale)
            } }
            val combined = italian.await() + candidates
            val italianCount = orderedVideos(combined).count(::isItalian)
            if (italianCount >= TrailerPreviewPolicy.MAX_TRAILER_CANDIDATES) {
                english.cancel(); original.cancel()
                return@coroutineScope previewOrdered(combined)
            }
            val budget = if (italianCount > 0) 1800L else 4000L
            val extra = withTimeoutOrNull(budget) { english.await() + original.await() }
                ?: ((if (english.isCompleted) english.await() else emptyList()) +
                    (if (original.isCompleted) original.await() else emptyList()))
            english.cancel(); original.cancel()
            previewOrdered(combined + extra)
        }
    }
}
