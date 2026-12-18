package com.streamflixreborn.streamflix.fragments.tv_shows

import android.util.Log
import com.streamflixreborn.streamflix.providers.Lab195Catalogue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.database.AppDatabase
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

class TvShowsViewModel(database: AppDatabase) : ViewModel() {

    private val _state = MutableStateFlow<State>(State.Loading)
    
    init {
        // Listen for provider changes and reload data
        viewModelScope.launch {
            ProviderChangeNotifier.providerChangeFlow.collect {
                getTvShows()
            }
        }
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<State> = combine(
        _state,
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    if (state.tvShows.isEmpty()) {
                        emit(emptyList())
                    } else {
                        emitAll(Lab195Catalogue.rows(state.tvShows.map { it.id }) { ids -> database.tvShowDao().getByIds(ids) })
                    }
                }
                else -> emit(emptyList<TvShow>())
            }
        },
    ) { state, tvShowsDb ->
        when (state) {
            is State.SuccessLoading -> {
                val tvShowsById = tvShowsDb.associateBy { it.id }
                State.SuccessLoading(
                    tvShows = state.tvShows.map { tvShow ->
                        tvShowsById[tvShow.id]
                            ?.takeIf { !tvShow.isSame(it) }
                            ?.let { tvShow.copy().merge(it) }
                            ?: tvShow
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
        data class SuccessLoading(val tvShows: List<TvShow>, val hasMore: Boolean) : State()
        data class FailedLoading(val error: Exception) : State()
    }

    init {
        getTvShows()
    }


    private val gate = Mutex()

    fun getTvShows() = viewModelScope.launch(Dispatchers.IO) {
        gate.withLock { advance(null) }
    }

    fun loadMoreTvShows() = viewModelScope.launch(Dispatchers.IO) {
        val prior = _state.value as? State.SuccessLoading ?: return@launch
        if (!prior.hasMore || !gate.tryLock()) return@launch
        try {
            if (_state.value === prior) advance(prior)
        } finally { gate.unlock() }
    }

    private suspend fun advance(prior: State.SuccessLoading?) {
        val previous = prior?.tvShows.orEmpty()
        _state.emit(if (prior == null) State.Loading else State.LoadingMore)
        try {
            val provider = requireNotNull(UserPreferences.currentProvider)
            val batch = Lab195Catalogue.next<TvShow>(
                if (prior == null) 0 else page, previous.mapTo(hashSetOf()) { it.id },
                { it.id }, { ParentalControlUtils.filterItems(it).filterIsInstance<TvShow>() }
            ) { index -> provider.getTvShows(index) }
            page = batch.page
            _state.emit(State.SuccessLoading(previous + batch.additions, batch.more))
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.w("TvShowsViewModel", "Errore pagina catalogo", error)
            _state.emit(prior ?: State.FailedLoading(error))
        }
    }
}
