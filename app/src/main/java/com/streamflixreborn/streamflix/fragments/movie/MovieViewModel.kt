package com.streamflixreborn.streamflix.fragments.movie

import android.util.Log
import com.streamflixreborn.streamflix.providers.Cb01Denied
import com.streamflixreborn.streamflix.providers.CB01Provider
import com.streamflixreborn.streamflix.providers.Cb01ActorFilm
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.providers.TmdbProvider
import com.streamflixreborn.streamflix.utils.DirectorCredits
import com.streamflixreborn.streamflix.utils.TmdbUtils
import java.util.Calendar
import com.streamflixreborn.streamflix.utils.EpisodeManager
import com.streamflixreborn.streamflix.utils.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

class MovieViewModel(id: String, private val database: AppDatabase) : ViewModel() {

    private val _state = MutableStateFlow<State>(State.Loading)
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<State> = combine(
        _state,
        database.movieDao().getByIdAsFlow(id),
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    val movies = state.movie.recommendations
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
                    val tvShows = state.movie.recommendations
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
    ) { state, movieDb, moviesDb, tvShowsDb ->
        when (state) {
            is State.SuccessLoading -> {
                val moviesById = moviesDb.associateBy { it.id }
                val tvShowsById = tvShowsDb.associateBy { it.id }
                State.SuccessLoading(
                    movie = state.movie.copy(
                        recommendations = state.movie.recommendations.map { show ->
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
                    ).also { movie ->
                        movieDb?.let { movie.merge(it) }
                    }
                )
            }
            else -> state
        }
    }.flowOn(Dispatchers.IO)

    sealed class State {
        data object Loading : State()
        data class SuccessLoading(val movie: Movie) : State()
        data class FailedLoading(val error: Exception) : State()
    }

    init {
        EpisodeManager.clearEpisodes()
        getMovie(id)
    }


    internal fun showSavedCard(error: Cb01Denied) {
        val current = _state.value as? State.FailedLoading ?: return
        if (current.error !== error) return
        val source = UserPreferences.currentProvider
        if (source !is CB01Provider || !Cb01ActorFilm.enabled(source.name, source.baseUrl)) return
        val card = error.saved ?: return
        _state.value = State.SuccessLoading(card)
    }

    fun getMovie(id: String) = viewModelScope.launch(Dispatchers.IO) {
        _state.emit(State.Loading)

        try {
            val source = UserPreferences.currentProvider
            val cbSpace = source is CB01Provider && Cb01ActorFilm.enabled(source.name, source.baseUrl)
            val saved = if (cbSpace) database.movieDao().getById(id) else null
            val tmdbDirectedId = DirectorCredits.directedMovieId(id) ?: DirectorCredits.catalogMovieId(id)
                ?: if (cbSpace && saved == null) Cb01ActorFilm.metadataId(id) else null
            if (tmdbDirectedId != null) {
                // A director's catalogue is TMDb metadata, independent of the
                // active streaming provider. Do not alter the selected provider.
                val language = UserPreferences.currentProvider?.language ?: "it"
                val selected = if (cbSpace) {
                    Cb01Denied.check(id, saved, { Cb01Denied.Stage.METADATA }) {
                        TmdbProvider(language).getMovie(tmdbDirectedId.toString())
                    }
                } else TmdbProvider(language).getMovie(tmdbDirectedId.toString())
                if (cbSpace) selected.id = id
                _state.emit(State.SuccessLoading(selected))
                return@launch
            }
            val movie = if (cbSpace && source is CB01Provider) {
                source.savedMovie(id, saved)
            } else UserPreferences.currentProvider!!.getMovie(id)

            database.movieDao().getById(id)?.let { movieDb ->
                movie.merge(movieDb)
            }
            database.movieDao().insert(movie)

            _state.emit(State.SuccessLoading(movie))
            // Metadata enrichment runs AFTER the visible movie details. A
            // provider's own director IDs may not be TMDb person IDs, so use
            // the verified TMDb film match before creating clickable tiles.
            if (UserPreferences.enableTmdb &&
                (movie.directors.none { DirectorCredits.directorPersonId(it.id) != null } ||
                    movie.poster.isNullOrBlank() || movie.overview.isNullOrBlank() ||
                    movie.cast.isEmpty() || movie.trailer.isNullOrBlank())) {
                val year = movie.released?.get(Calendar.YEAR)
                val tmdbMatch = try {
                    TmdbUtils.getMovie(movie.title, year, "it")
                } catch (e:kotlinx.coroutines.CancellationException) { throw e }
                  catch (_:Exception) { null }
                val verified = if (DirectorCredits.matchesSourceMovie(
                        movie.imdbId, tmdbMatch?.imdbId, year,
                        tmdbMatch?.released?.get(Calendar.YEAR))) {
                    tmdbMatch?.directors.orEmpty()
                } else emptyList()
                val matched = DirectorCredits.reconcileWithSource(movie.directors, verified)
                if (tmdbMatch != null && com.streamflixreborn.streamflix.utils.VisionMetadataPolicy.sameTitle(
                        movie.imdbId, tmdbMatch.imdbId, movie.title, tmdbMatch.title, year,
                        tmdbMatch.released?.get(Calendar.YEAR))) {
                    val enriched = movie.copy(
                        overview = movie.overview?.takeIf { it.isNotBlank() } ?: tmdbMatch.overview,
                        poster = movie.poster?.takeIf { it.isNotBlank() } ?: tmdbMatch.poster,
                        banner = movie.banner?.takeIf { it.isNotBlank() } ?: tmdbMatch.banner,
                        trailer = movie.trailer?.takeIf { it.isNotBlank() } ?: tmdbMatch.trailer,
                        cast = movie.cast.ifEmpty { tmdbMatch.cast },
                        directors = matched.ifEmpty { movie.directors },
                    ).merge(movie)
                    _state.emit(State.SuccessLoading(enriched))
                } else if (matched.isNotEmpty()) {
                    _state.emit(State.SuccessLoading(movie.copy(directors = matched).merge(movie)))
                }
            }
        } catch (e: Exception) {
            Log.e("MovieViewModel", "getMovie: ", e)
            _state.emit(State.FailedLoading(e))
        }
    }
}
