package com.streamflixreborn.streamflix.utils

import android.content.Context
import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.models.WatchItem.WatchHistory

internal object ResumePoint {
    fun keys(provider: String, id: String, imdb: String?, episode: Int? = null,
             season: Int? = null, series: String? = null): List<String> {
        val scope = if (episode == null) "movie" else "episode:$season:$episode"
        val local = "$scope:local:${provider.length}:$provider:${series.orEmpty()}:$id"
        val canonical = imdb?.trim()?.lowercase()?.takeIf { it.matches(Regex("tt[0-9]{5,12}")) }
        return if (canonical != null && (episode == null || (season != null && episode > 0)))
            listOf(local,"$scope:imdb:$canonical") else listOf(local)
    }
    private fun keys(v: Video.Type): List<String> {
        val p = UserPreferences.currentProvider?.name.orEmpty()
        return when (v) {
            is Video.Type.Movie -> keys(p,v.id,v.imdbId)
            is Video.Type.Episode -> keys(p,v.id,v.tvShow.imdbId,v.number,v.season.number,v.tvShow.id)
        }
    }
    private fun store(context: Context) = context.applicationContext.getSharedPreferences(
        "vision_playback_v1", Context.MODE_PRIVATE)

    fun complete(position: Long, duration: Long) =
        duration > 0 && position > 0 && position >= duration - minOf(3000L,duration/100)

    fun save(context: Context, type: Video.Type, position: Long, duration: Long, ended: Boolean) {
        if (duration <= 0 || position < 0 || (!ended && position == 0L)) return
        val point = if (ended || complete(position,duration)) 0L else position
        val value = "${System.currentTimeMillis()}|$point|$duration"
        val editor = store(context).edit()
        keys(type).forEach { editor.putString(it,value) }
        editor.apply()
    }

    private fun read(context: Context, keys: List<String>, history: WatchHistory?): WatchHistory? {
        val prefs = store(context)
        return keys.mapNotNull { key ->
            val values = prefs.getString(key,null)?.split('|')?.mapNotNull { it.toLongOrNull() }
            if (values?.size == 3) WatchHistory(values[0],values[1],values[2]) else null
        }.maxByOrNull { it.lastEngagementTimeUtcMillis } ?: history
    }

    fun movie(context: Context, movie: Movie) = read(context,
        keys(UserPreferences.currentProvider?.name.orEmpty(),movie.id,movie.imdbId),movie.watchHistory)

    fun episode(context: Context, item: Episode, show: TvShow? = item.tvShow,
                season: Int? = item.season?.number) = read(context,
        keys(UserPreferences.currentProvider?.name.orEmpty(),item.id,show?.imdbId,item.number,season,show?.id),
        item.watchHistory)

    fun start(context: Context, type: Video.Type, history: WatchHistory?, initial: Boolean): Long {
        val restart = when (type) {
            is Video.Type.Movie -> type.restart
            is Video.Type.Episode -> type.restart
        }
        if (initial && restart) return 0L
        return position(read(context,keys(type),history))
    }
    fun position(h: WatchHistory?): Long =
        h?.lastPlaybackPositionMillis?.takeIf { it > 0 && !complete(it,h.durationMillis) } ?: 0L
    fun label(ms: Long): String {
        val seconds = ms / 1000
        return if (seconds >= 3600) "Continua %d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)
            else "Continua %d:%02d".format(seconds/60,seconds%60)
    }
}
