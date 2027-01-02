package com.streamflixreborn.streamflix.fragments.people

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.DirectorCredits
import com.streamflixreborn.streamflix.providers.TmdbProvider
import com.streamflixreborn.streamflix.utils.TMDb3
import com.streamflixreborn.streamflix.utils.TMDb3.w500
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

class PeopleViewModel(private val id: String, database: AppDatabase,
    private val artistName: String? = null, private val artistImage: String? = null
) : ViewModel() {
    internal val wall = ArtistWall()
    internal var role = ArtistRole.ALL
    internal var sort = ArtistSort.NEW
    internal var credits: Map<String, ArtistCredit> = emptyMap()
        private set
    internal var gridPosition: android.os.Parcelable? = null
    internal var kind = ArtistKind.ALL
    internal var personId: Int? = null
    internal var facts: FilmFacts? = null
    internal var gridFocus = -1

    private suspend fun <T> optional(block: suspend () -> T): T? = try { block() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { null }


    private val _state = MutableStateFlow<State>(State.Loading)
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<State> = combine(
        _state,
        _state.transformLatest { state ->
            when (state) {
                is State.SuccessLoading -> {
                    val movies = state.people.filmography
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
                    val tvShows = state.people.filmography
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
    ) { state, moviesDb, tvShowsDb ->
        when (state) {
            is State.SuccessLoading -> {
                val moviesById = moviesDb.associateBy { it.id }
                val tvShowsById = tvShowsDb.associateBy { it.id }
                State.SuccessLoading(
                    people = state.people.copy(
                        filmography = state.people.filmography.map { item ->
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

    private var previousPage: State.SuccessLoading? = null
    internal fun lastLoaded() = (_state.value as? State.SuccessLoading) ?: previousPage
    private var page = 1

    sealed class State {
        data object Loading : State()
        data object LoadingMore : State()
        data class SuccessLoading(val people: People, val hasMore: Boolean) : State()
        data class FailedLoading(val error: Exception) : State()
    }

    init {
        getPeople(id)
    }


    fun getPeople(id: String) = viewModelScope.launch(Dispatchers.IO) {
        _state.emit(State.Loading)

        try {
            val verifiedDirectorId = DirectorCredits.directorPersonId(id)
            val actorId = DirectorCredits.actorPersonId(id)
            val provider = UserPreferences.currentProvider
            val lang = provider?.language ?: "it"
            val known = verifiedDirectorId ?: actorId ?: if (provider is TmdbProvider) id.toIntOrNull() else null
            val native = if (known == null) optional { provider?.getPeople(id, 1) } else null
            val target = known ?: optional {
                ArtistLoader.identify(native?.name?.takeIf { it.isNotBlank() } ?: artistName,
                    native?.image ?: artistImage, lang)
            }
            val enriched = target?.let { pid ->
                optional { ArtistLoader.load(id, pid, lang, provider is TmdbProvider && id.toIntOrNull() != null, native) }
            }
            personId = target
            credits = enriched?.credits.orEmpty()
            if (enriched != null) {
                page = 1
                _state.emit(State.SuccessLoading(enriched.person, native?.filmography?.isNotEmpty() == true))
                return@launch
            }
            if (verifiedDirectorId != null) {
                // Distinct from the ordinary actor filmography: the TMDb
                // MOVIE_CREDITS crew job must explicitly equal Director.
                val language = UserPreferences.currentProvider?.language ?: "it"
                val person = TMDb3.People.details(
                    personId = verifiedDirectorId,
                    appendToResponse = listOf(TMDb3.Params.AppendToResponse.Person.MOVIE_CREDITS),
                    language = language,
                )
                val creditedMovies = DirectorCredits.directedMovies(person.movieCredits?.crew)
                val director = People(
                    id = id,
                    name = person.name,
                    image = person.profilePath?.w500,
                    biography = person.biography,
                    placeOfBirth = person.placeOfBirth,
                    birthday = person.birthday,
                    deathday = person.deathday,
                    filmography = creditedMovies,
                )
                page = 1
                _state.emit(State.SuccessLoading(director, false))
                return@launch
            }
            // TMDb actors reached through a director's film must remain
            // addressable even if the current streaming provider has other IDs.
            val tmdbActorId = DirectorCredits.actorPersonId(id)
            if (tmdbActorId != null) {
                val actor = TmdbProvider(UserPreferences.currentProvider?.language ?: "it")
                    .getPeople(tmdbActorId.toString(), 1)
                _state.emit(State.SuccessLoading(actor.copy(
                    id = id,
                    filmography = DirectorCredits.preserveCatalogFilmography(actor.filmography),
                ), false))
                return@launch
            }
            val people = native ?: UserPreferences.currentProvider!!.getPeople(id)

            page = 1

            _state.emit(State.SuccessLoading(people, true))
        } catch (e: Exception) {
            Log.e("PeopleViewModel", "getPeople: ", e)
            _state.emit(State.FailedLoading(e))
        }
    }

    fun loadMorePeopleFilmography() = viewModelScope.launch(Dispatchers.IO) {
        // Director credits arrive as a complete, deduplicated list.
        if (DirectorCredits.directorPersonId(id) != null || DirectorCredits.actorPersonId(id) != null) return@launch
        val currentState = _state.value
        if (currentState is State.SuccessLoading && currentState.hasMore) {
            previousPage = currentState
            if (!_state.compareAndSet(currentState, State.LoadingMore)) return@launch

            try {
                val people = UserPreferences.currentProvider!!.getPeople(id, page + 1)

                page += 1

                _state.emit(
                    State.SuccessLoading(
                        people = currentState.people.copy(
                            filmography = (currentState.people.filmography + people.filmography).distinctBy { it.artistKey() }
                        ),
                        hasMore = people.filmography.any { incoming -> currentState.people.filmography.none { it.artistKey() == incoming.artistKey() } },
                    )
                )
            } catch (e: Exception) {
                Log.e("PeopleViewModel", "loadMorePeopleFilmography: ", e)
                _state.compareAndSet(State.LoadingMore, currentState.copy(hasMore = false))
            }
        }
    }
}
