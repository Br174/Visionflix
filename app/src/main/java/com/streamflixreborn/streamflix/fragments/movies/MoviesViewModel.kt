package com.streamflixreborn.streamflix.fragments.movies

import android.util.Log
import com.streamflixreborn.streamflix.providers.Lab195Catalogue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.models.Movie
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

class MoviesViewModel(database: AppDatabase) : ViewModel() {

    private val _state = MutableStateFlow<State>(State.Loading)
    
    init {
        // Listen for provider changes and reload data
        viewModelScope.launch {
            ProviderChangeNotifier.providerChangeFlow.collect {
                getMovies()
            }
        }
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<State> = combine(
        _state,
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    if (state.movies.isEmpty()) {
                        emit(emptyList())
                    } else {
                        emitAll(Lab195Catalogue.rows(state.movies.map { it.id }) { ids -> database.movieDao().getByIds(ids) })
                    }
                }
                else -> emit(emptyList<Movie>())
            }
        },
    ) { state, moviesDb ->
        when (state) {
            is State.SuccessLoading -> {
                val moviesById = moviesDb.associateBy { it.id }
                State.SuccessLoading(
                    movies = state.movies.map { movie ->
                        moviesById[movie.id]
                            ?.takeIf { !movie.isSame(it) }
                            ?.let { movie.copy().merge(it) }
                            ?: movie
                    },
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
        data class SuccessLoading(val movies: List<Movie>, val hasMore: Boolean) : State()
        data class FailedLoading(val error: Exception) : State()
    }

    init {
        getMovies()
    }


    private val gate = Mutex()

    fun getMovies() = viewModelScope.launch(Dispatchers.IO) {
        gate.withLock { advance(null) }
    }

    fun loadMoreMovies() = viewModelScope.launch(Dispatchers.IO) {
        val prior = _state.value as? State.SuccessLoading ?: return@launch
        if (!prior.hasMore || !gate.tryLock()) return@launch
        try {
            if (_state.value === prior) advance(prior)
        } finally { gate.unlock() }
    }

    private suspend fun advance(prior: State.SuccessLoading?) {
        val previous = prior?.movies.orEmpty()
        _state.emit(if (prior == null) State.Loading else State.LoadingMore)
        try {
            val provider = requireNotNull(UserPreferences.currentProvider)
            val batch = Lab195Catalogue.next<Movie>(
                if (prior == null) 0 else page, previous.mapTo(hashSetOf()) { it.id },
                { it.id }, { ParentalControlUtils.filterItems(it).filterIsInstance<Movie>() }
            ) { index -> provider.getMovies(index) }
            page = batch.page
            _state.emit(State.SuccessLoading(previous + batch.additions, batch.more))
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.w("MoviesViewModel", "Errore pagina catalogo", error)
            _state.emit(prior ?: State.FailedLoading(error))
        }
    }
}
