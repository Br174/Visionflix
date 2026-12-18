package com.streamflixreborn.streamflix.fragments.genre

import android.util.Log
import com.streamflixreborn.streamflix.providers.Lab195Catalogue
import com.streamflixreborn.streamflix.providers.Lab200Library
import com.streamflixreborn.streamflix.models.Show
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.utils.ParentalControlUtils
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.ProviderChangeNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

class GenreViewModel(private val id: String, database: AppDatabase) : ViewModel() {

    private val gate = Mutex()
    private val _state = MutableStateFlow<State>(State.Loading)
    
    init {
        // Listen for provider changes and reload data
        viewModelScope.launch {
            ProviderChangeNotifier.providerChangeFlow.collect {
                getGenre(id)
            }
        }
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<State> = combine(
        _state,
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    val movies = state.genre.shows
                        .filterIsInstance<Movie>()
                    if (movies.isEmpty()) {
                        emit(emptyList())
                    } else {
                        emitAll(Lab195Catalogue.rows(movies.map { it.id }) { ids -> database.movieDao().getByIds(ids) })
                    }
                }
                else -> emit(emptyList<Movie>())
            }
        },
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    val tvShows = state.genre.shows
                        .filterIsInstance<TvShow>()
                    if (tvShows.isEmpty()) {
                        emit(emptyList())
                    } else {
                        emitAll(Lab195Catalogue.rows(tvShows.map { it.id }) { ids -> database.tvShowDao().getByIds(ids) })
                    }
                }
                else -> emit(emptyList<TvShow>())
            }
        },
    ) { state, moviesDb, tvShowsDb ->
        when (state) {
            is State.SuccessLoading -> {
                val moviesById = moviesDb.associateBy { it.id }
                val tvShowsById = tvShowsDb.associateBy { it.id }
                State.SuccessLoading(
                    genre = state.genre.copy(
                        shows = state.genre.shows.map { item ->
                            when (item) {
                                is Movie -> moviesById[item.id]
                                    ?.takeIf { !item.isSame(it) }
                                    ?.let { item.copy().merge(it) }
                                    ?: item
                                is TvShow -> tvShowsById[item.id]
                                    ?.takeIf { !item.isSame(it) }
                                    ?.let { item.copy().merge(it) }
                                    ?: item
                            }
                        }
                    ),
                    hasMore = state.hasMore
                )
            }
            else -> state
        }
    }.flowOn(Dispatchers.IO)

    private var page = 1

    sealed class State {
        data object Loading : State()
        data object LoadingMore : State()
        data class SuccessLoading(val genre: Genre, val hasMore: Boolean) : State()
        data class FailedLoading(val error: Exception) : State()
    }

    init {
        getGenre(id)
    }


    fun getGenre(id: String) = viewModelScope.launch(Dispatchers.IO) {
        gate.withLock { advance(id,null) }
    }
    fun loadMoreGenreShows() = viewModelScope.launch(Dispatchers.IO) {
        if (!gate.tryLock()) return@launch
        try {
            val prior = _state.value as? State.SuccessLoading ?: return@launch
            if (prior.hasMore) advance(id,prior)
        } finally { gate.unlock() }
    }
    private suspend fun advance(id: String, prior: State.SuccessLoading?) {
        _state.emit(if (prior == null) State.Loading else State.LoadingMore)
        try {
            val provider = requireNotNull(UserPreferences.currentProvider)
            val previous = prior?.genre?.shows.orEmpty()
            var title = prior?.genre?.name.orEmpty()
            val batch = Lab195Catalogue.next<Show>(if (prior == null) 0 else page,
                previous.mapTo(hashSetOf()) { Lab200Library.key(it) },
                { Lab200Library.key(it) }, { ParentalControlUtils.filterShows(it) }) { index ->
                val row = Lab200Library.genre(provider,id,index)
                if (row.name.isNotBlank()) title = row.name
                row.shows
            }
            page = batch.page
            _state.emit(State.SuccessLoading(Genre(id,title,previous+batch.additions),batch.more))
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) { _state.emit(prior ?: State.FailedLoading(e)) }
    }
}
