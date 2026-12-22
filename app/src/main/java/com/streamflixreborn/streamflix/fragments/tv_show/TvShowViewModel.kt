package com.streamflixreborn.streamflix.fragments.tv_show

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Season
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.utils.ArtworkRepair
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.DirectorCredits
import com.streamflixreborn.streamflix.utils.TmdbUtils
import com.streamflixreborn.streamflix.providers.TmdbProvider
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

class TvShowViewModel(
    id: String,
    private val database: AppDatabase,
    private val fallbackPoster: String? = null,
    private val fallbackBanner: String? = null,
) : ViewModel() {

    private val tmdbSeriesId = DirectorCredits.catalogTvId(id)

    private fun episodeSeasonKey(episode: Episode): String? {
        return episode.id.substringBeforeLast("/", "")
            .takeIf { it.isNotBlank() }
    }

    private fun episodesForSeason(episodes: List<Episode>, season: Season): List<Episode> {
        return episodes
            .filter { episode ->
                val episodeSeason = episode.season
                val seasonKey = episodeSeasonKey(episode)
                seasonKey == season.id ||
                    episodeSeason?.id == season.id ||
                    (
                        episodeSeason?.number != null &&
                            episodeSeason.number != 0 &&
                            episodeSeason.number == season.number
                        )
            }
            .sortedBy { it.number }
            .onEach { episode ->
                episode.season = season
            }
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<State> = combine(
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    val episodes = database.episodeDao().getByTvShowIdAsFlow(id).first()
                    state.tvShow.seasons.onEach { season ->
                        season.episodes = episodesForSeason(episodes, season)
                    }

                    if (episodes.isEmpty() && state.tvShow.seasons.isNotEmpty()) {
                        val firstSeason = state.tvShow.seasons.firstOrNull { it.number != 0 }
                            ?: state.tvShow.seasons.first()
                        getSeason(TvShow(id, ""), firstSeason)
                    } else {
                        val season = state.tvShow.seasons.let { seasons ->
                            seasons
                                .lastOrNull { season ->
                                    season.episodes.lastOrNull()?.isWatched == true ||
                                            season.episodes.any { it.isWatched }
                                }?.let { season ->
                                    if (season.episodes.lastOrNull()?.isWatched == true) {
                                        val next = seasons.getOrNull(seasons.indexOf(season) + 1)
                                        next ?: season
                                    } else season
                                }
                                ?: seasons.firstOrNull { season ->
                                    season.episodes.isEmpty() ||
                                            season.episodes.lastOrNull()?.isWatched == false
                                }
                        }

                        val episodeIndex = episodes
                            .filter { it.watchHistory != null }
                            .sortedByDescending { it.watchHistory?.lastEngagementTimeUtcMillis }
                            .indexOfFirst { it.watchHistory != null }.takeIf { it != -1 }
                            ?: season?.episodes?.indexOfLast { it.isWatched }
                                ?.takeIf { it != -1 && it + 1 < episodes.size }
                                ?.let { it + 1 }

                        if (
                            episodeIndex == null &&
                            season != null &&
                            (season.episodes.isEmpty() || state.tvShow.seasons.lastOrNull() == season)
                        ) {
                            getSeason(state.tvShow, season)
                        }
                    }
                }
                else -> {}
            }
            emit(state)
        },
        database.tvShowDao().getByIdAsFlow(id),
        database.episodeDao().getByTvShowIdAsFlow(id),
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    val movies = state.tvShow.recommendations
                        .filterIsInstance<Movie>()
                    if (movies.isEmpty()) {
                        emit(emptyList())
                    } else {
                        emitAll(database.movieDao().getByIds(movies.map { it.id }))
                    }
                }
                else -> emit(emptyList<Movie>())
            }
        },
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    val tvShows = state.tvShow.recommendations
                        .filterIsInstance<TvShow>()
                    if (tvShows.isEmpty()) {
                        emit(emptyList())
                    } else {
                        emitAll(database.tvShowDao().getByIds(tvShows.map { it.id }))
                    }
                }
                else -> emit(emptyList<TvShow>())
            }
        },
    ) { state, tvShowDb, episodesDb, moviesDb, tvShowsDb ->
        when (state) {
            is State.SuccessLoading -> {
                val moviesById = moviesDb.associateBy { it.id }
                val tvShowsById = tvShowsDb.associateBy { it.id }
                State.SuccessLoading(
                    tvShow = state.tvShow.copy(
                        seasons = (state.tvShow.seasons
                            .takeIf { seasons -> seasons.flatMap { it.episodes } != episodesDb }
                            ?.map { season ->
                                season.copy(
                                    episodes = episodesForSeason(episodesDb, season)
                                )
                            }
                            ?: state.tvShow.seasons)
                            .sortedWith(::compareSeasonsForDisplay),
                        recommendations = state.tvShow.recommendations.map { show ->
                            when (show) {
                                is Movie -> moviesById[show.id]
                                    ?.takeIf { !show.isSame(it) }
                                    ?.let { show.copy().merge(it) }
                                    ?: show
                                is TvShow -> tvShowsById[show.id]
                                    ?.takeIf { !show.isSame(it) }
                                    ?.let { show.copy().merge(it) }
                                    ?: show
                            }
                        },
                    ).also { tvShow ->
                        tvShowDb?.let { tvShow.merge(it) }
                    }
                )
            }
            else -> state
        }
    }.flowOn(Dispatchers.IO)

    sealed class State {
        data object Loading : State()
        data class SuccessLoading(val tvShow: TvShow) : State()
        data class FailedLoading(val error: Exception) : State()
    }

    private val _seasonState = MutableStateFlow<SeasonState>(SeasonState.Loading)

    sealed class SeasonState {
        data object Loading :  SeasonState()
        data class SuccessLoading(
            val tvShow: TvShow,
            val season: Season,
            val episodes: List<Episode>,
        ) : SeasonState()
        data class FailedLoading(val error: Exception) : SeasonState()
    }

    init {
        getTvShow(id)
    }

    private fun compareSeasonsForDisplay(season1: Season, season2: Season): Int {
        val key1 = season1.displaySortKey()
        val key2 = season2.displaySortKey()
        return compareValuesBy(key1, key2, SeasonSortKey::group, SeasonSortKey::seasonNumber, SeasonSortKey::partNumber)
    }

    private fun Season.displaySortKey(): SeasonSortKey {
        val title = title.orEmpty()
        val seasonMatch = Regex("""\bSeason\s+(\d+)\b""", RegexOption.IGNORE_CASE).find(title)
        val partMatch = Regex("""\bPart\s+(\d+)\b""", RegexOption.IGNORE_CASE).find(title)
        val isNumberedSeason = title.isBlank() || seasonMatch != null
        val seasonNumber = seasonMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: number
        val partNumber = partMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        return when {
            !isNumberedSeason -> SeasonSortKey(group = 1, seasonNumber = seasonNumber.takeIf { it != 0 } ?: Int.MAX_VALUE, partNumber = partNumber)
            seasonNumber == 0 -> SeasonSortKey(group = 2, seasonNumber = Int.MAX_VALUE, partNumber = partNumber)
            else -> SeasonSortKey(group = 0, seasonNumber = seasonNumber, partNumber = partNumber)
        }
    }

    private data class SeasonSortKey(
        val group: Int,
        val seasonNumber: Int,
        val partNumber: Int,
    )


    fun getTvShow(id: String) = viewModelScope.launch(Dispatchers.IO) {
        _state.emit(State.Loading)

        try {
            // Actor filmographies from TMDb retain their original series IDs.
            val tvShow = if (tmdbSeriesId != null) {
                TmdbProvider(UserPreferences.currentProvider?.language ?: "it")
                    .getTvShow(tmdbSeriesId.toString())
            } else UserPreferences.currentProvider!!.getTvShow(id)

            if (!ArtworkRepair.isRemoteArtworkUrl(tvShow.poster) && ArtworkRepair.isRemoteArtworkUrl(fallbackPoster)) {
                tvShow.poster = fallbackPoster
            }
            if (!ArtworkRepair.isRemoteArtworkUrl(tvShow.banner) && ArtworkRepair.isRemoteArtworkUrl(fallbackBanner)) {
                tvShow.banner = fallbackBanner
            }
            if (!ArtworkRepair.isRemoteArtworkUrl(tvShow.banner) && ArtworkRepair.isRemoteArtworkUrl(tvShow.poster)) {
                tvShow.banner = tvShow.poster
            }

            database.tvShowDao().getById(tvShow.id)?.let { tvShowDb ->
                tvShow.merge(tvShowDb)
            }
            val orderedSeasons = tvShow.seasons.sortedWith(::compareSeasonsForDisplay)
            val orderedTvShow = tvShow.copy(seasons = orderedSeasons)

            database.tvShowDao().insert(orderedTvShow)

            val tvShowCopy = orderedTvShow.copy()
            orderedTvShow.seasons.forEach { season ->
                season.tvShow = tvShowCopy
            }
            database.seasonDao().insertAll(orderedTvShow.seasons)

            _state.emit(State.SuccessLoading(orderedTvShow))

            // Enrich every ordinary series detail, regardless of entry tab.
            // Only validated director crew can become a clickable tile.
            if (tmdbSeriesId == null && UserPreferences.enableTmdb &&
                (orderedTvShow.directors.none { DirectorCredits.directorPersonId(it.id) != null } ||
                    orderedTvShow.poster.isNullOrBlank() || orderedTvShow.overview.isNullOrBlank() ||
                    orderedTvShow.cast.isEmpty() || orderedTvShow.trailer.isNullOrBlank())) {
                val year = orderedTvShow.released?.get(Calendar.YEAR)
                val metadata = try {
                    TmdbUtils.getTvShow(orderedTvShow.title, year, "it")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                  catch (_: Exception) { null }
                if (metadata != null && DirectorCredits.matchesSourceMovie(
                        orderedTvShow.imdbId, metadata.imdbId, year,
                        metadata.released?.get(Calendar.YEAR))) {
                    val directors = DirectorCredits.reconcileWithSource(
                        orderedTvShow.directors, metadata.directors)
                    if (com.streamflixreborn.streamflix.utils.VisionMetadataPolicy.sameTitle(
                            orderedTvShow.imdbId, metadata.imdbId, orderedTvShow.title, metadata.title,
                            year, metadata.released?.get(Calendar.YEAR))) {
                        val enriched = orderedTvShow.copy(
                            overview = orderedTvShow.overview?.takeIf { it.isNotBlank() } ?: metadata.overview,
                            poster = orderedTvShow.poster?.takeIf { it.isNotBlank() } ?: metadata.poster,
                            banner = orderedTvShow.banner?.takeIf { it.isNotBlank() } ?: metadata.banner,
                            trailer = orderedTvShow.trailer?.takeIf { it.isNotBlank() } ?: metadata.trailer,
                            cast = orderedTvShow.cast.ifEmpty { metadata.cast },
                            directors = directors.ifEmpty { orderedTvShow.directors },
                        ).merge(orderedTvShow)
                        _state.emit(State.SuccessLoading(enriched))
                    } else if (directors.isNotEmpty()) {
                        _state.emit(State.SuccessLoading(orderedTvShow.copy(directors = directors).merge(orderedTvShow)))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("TvShowViewModel", "getTvShow: ", e)
            _state.emit(State.FailedLoading(e))
        }
    }

    private fun getSeason(tvShow: TvShow, season: Season) = viewModelScope.launch(Dispatchers.IO) {
        _seasonState.emit(SeasonState.Loading)

        try {
            val episodes = if (tmdbSeriesId != null) {
                TmdbProvider(UserPreferences.currentProvider?.language ?: "it")
                    .getEpisodesBySeason(season.id)
            } else UserPreferences.currentProvider!!.getEpisodesBySeason(season.id)
            val ids = episodes.map { it.id }
            val episodeMap = episodes.associateBy { it.id }

            ids.chunked(400).forEach { chunk ->
                database.episodeDao()
                    .getByIds(chunk)
                    .forEach { episodeDb ->
                        episodeMap[episodeDb.id]?.merge(episodeDb)
                    }
            }

            episodes.forEach { episode ->
                episode.tvShow = tvShow
                episode.season = season
            }

            database.episodeDao().insertAll(episodes)

            _seasonState.emit(SeasonState.SuccessLoading(tvShow, season, episodes))
        } catch (e: Exception) {
            Log.e("TvShowViewModel", "getSeason: ", e)
            _seasonState.emit(SeasonState.FailedLoading(e))
        }
    }
}
