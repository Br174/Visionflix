package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Only metadata from the selected catalogue. Never search another catalogue by title. */
internal class StreamingCommunityReaders {
    private val ids = LinkedHashMap<Pair<String, String>, Int>(32, 0.75f, true)

    @Synchronized
    fun remember(host: String, title: String, tmdb: Int?) {
        if (tmdb == null || tmdb <= 0 || title.isBlank()) return
        ids[host to title] = tmdb
        if (ids.size > 128) ids.remove(ids.keys.first())
    }

    @Synchronized
    fun clear() = ids.clear()

    suspend fun servers(
        host: String,
        id: String,
        type: Video.Type,
        cloud: Video.Server?,
        lookup: suspend (String) -> Int?,
        makeServer: (Video.Type) -> Video.Server,
    ): List<Video.Server> {
        val primary = listOfNotNull(cloud)
        val title = id.substringBefore('?').substringBefore('-')
        if (title.isEmpty() || !title.all { it in '0'..'9' }) return primary
        val cached = synchronized(this) { ids[host to title] }
        val mapped = cached ?: try {
            // A resume can skip the detail page. Bound that optional lookup.
            withTimeoutOrNull(12000L) { lookup(title) }?.also { remember(host, title, it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (mapped == null || mapped <= 0) return primary

        // This is a private copy for the reader, never the ID used to save progress.
        val target = when (type) {
            is Video.Type.Movie -> type.copy(id = mapped.toString())
            is Video.Type.Episode -> {
                if (type.season.number < 0 || type.number <= 0) return primary
                type.copy(tvShow = type.tvShow.copy(id = mapped.toString()))
            }
        }
        return primary + makeServer(target)
    }

    companion object {
        fun iframe(host: String, lang: String, id: String): String {
            val root = "https://$host/$lang/iframe/"
            return if ("?episode_id=" in id) {
                val episode = id.substringAfter("episode_id=").substringBefore('&')
                root + id.substringBefore('?') + "?episode_id=$episode&next_episode=1&language=$lang"
            } else {
                root + id.substringBefore('-') + "?language=$lang"
            }
        }
    }
}
