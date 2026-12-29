package com.streamflixreborn.streamflix.fragments.player

import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.providers.IptvProvider
import com.streamflixreborn.streamflix.providers.Provider
import com.streamflixreborn.streamflix.providers.TmdbProvider
import com.streamflixreborn.streamflix.providers.WebSourceFallback
import com.streamflixreborn.streamflix.utils.CustomTabHelper
import com.streamflixreborn.streamflix.utils.EpisodeManager
import com.streamflixreborn.streamflix.utils.OpenSubtitles
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import com.streamflixreborn.streamflix.utils.SubDL

class PlayerViewModel(
    videoType: Video.Type,
    id: String,
) : ViewModel() {

    private val _state = MutableStateFlow<State>(State.LoadingServers)
    val state: Flow<State> = _state

    // Provider used by the current playback session.
    private var playbackProvider: Provider? = null

    private val _subtitleState = MutableSharedFlow<SubtitleState>()
    val subtitleState: SharedFlow<SubtitleState> = _subtitleState

    private val _playPreviousOrNextEpisode = MutableSharedFlow<Video.Type.Episode>()
    val playPreviousOrNextEpisode: SharedFlow<Video.Type.Episode> = _playPreviousOrNextEpisode
    init {
        getServers(videoType, id)
        getSubtitles(videoType)
    }

    fun playEpisode(direction: Direction) {
        val hasEpisode = when (direction) {
            Direction.PREVIOUS -> EpisodeManager.hasPreviousEpisode()
            Direction.NEXT -> EpisodeManager.hasNextEpisode()
        }

        if (!hasEpisode) return

        val ep = when (direction) {
            Direction.PREVIOUS -> EpisodeManager.getPreviousEpisode()
            Direction.NEXT -> EpisodeManager.getNextEpisode()
        } ?: return

        val nextEpisode = Video.Type.Episode(
            id = ep.id,
            number = ep.number,
            title = ep.title,
            poster = ep.poster,
            overview = ep.overview,
            tvShow = Video.Type.Episode.TvShow(
                id = ep.tvShow.id,
                title = ep.tvShow.title,
                poster = ep.tvShow.poster,
                banner = ep.tvShow.banner,
                releaseDate = ep.tvShow.releaseDate,
                imdbId = ep.tvShow.imdbId
            ),
            season = Video.Type.Episode.Season(
                number = ep.season.number,
                title = ep.season.title
            )
        )

        playEpisode(nextEpisode)

        viewModelScope.launch {
            _playPreviousOrNextEpisode.emit(nextEpisode)
        }
    }

    enum class Direction { PREVIOUS, NEXT }
        private fun titleOf(videoType: Video.Type): String = when (videoType) {
        is Video.Type.Movie -> videoType.title
        is Video.Type.Episode -> videoType.tvShow.title
    }

    private fun normalizedTitle(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9àèéìòù]"), "")

    private fun matchesTitle(item: AppAdapter.Item, target: String, videoType: Video.Type): Boolean {
        val candidate = when (item) {
            is Movie -> item.title
            is TvShow -> item.title
            else -> return false
        }
        val correctType = if (videoType is Video.Type.Movie) item is Movie else item is TvShow
        if (!correctType) return false
        val normalizedCandidate = normalizedTitle(candidate)
        val normalizedTarget = normalizedTitle(target)
        return normalizedCandidate == normalizedTarget ||
            normalizedCandidate.contains(normalizedTarget) ||
            normalizedTarget.contains(normalizedCandidate)
    }

    private suspend fun findItalianProviderServers(
        currentProvider: Provider,
        videoType: Video.Type,
    ): Pair<Provider, List<Video.Server>>? {
        val targetTitle = titleOf(videoType).trim()
        if (targetTitle.isEmpty()) return null

        val candidates = Provider.providers.keys
            .filter { provider ->
                provider !== currentProvider &&
                    provider.language.equals("it", ignoreCase = true) &&
                    provider !is IptvProvider &&
                    !provider.name.startsWith("CineSearch ·") &&
                    !provider.name.startsWith("TMDb (")
            }
            .distinctBy { provider -> provider.name to provider.baseUrl }

        for (candidate in candidates) {
            try {
                val match = candidate.search(targetTitle, 1)
                    .firstOrNull { item -> matchesTitle(item, targetTitle, videoType) }
                    ?: continue
                val matchedId = when (match) {
                    is Movie -> match.id
                    is TvShow -> match.id
                    else -> continue
                }
                val servers = candidate.getServers(matchedId, videoType)
                if (servers.isNotEmpty()) {
                    Log.i(
                        "PlayerViewModel",
                        "Fallback provider selezionato: ${candidate.name} per '$targetTitle'",
                    )
                    return candidate to servers
                }
            } catch (error: Throwable) {
                Log.w(
                    "PlayerViewModel",
                    "Provider italiano non disponibile ${candidate.name}: ${error.message}",
                )
            }
        }
        return null
    }

    private fun getServers(videoType: Video.Type, id: String) = viewModelScope.launch(Dispatchers.IO) {
        Log.d("PlayerViewModel", "Inizio ricerca server per ID: $id")
        lastVideoType = videoType
        lastId = id
        _state.emit(State.LoadingServers)

        val provider = UserPreferences.currentProvider
        if (provider == null) {
            _state.emit(State.FailedLoadingServers(Exception("Provider non disponibile")))
            return$launch
        }

        playbackProvider = provider
        var primaryError: Throwable? = null

        // TMDB Italia è solo catalogo: non usa i propri estrattori.
        val primaryServers = if (provider is TmdbProvider && provider.language.equals("it", true)) {
            emptyList()
        } else {
            runCatching {
                provider.getServers(id, videoType)
            }.onFailure {
                primaryError = it
                Log.e("PlayerViewModel", "Errore server nativi ${provider.name}: ${it.message}")
            }.getOrDefault(emptyList())
        }

        val resolved = if (primaryServers.isEmpty()) {
            findItalianProviderServers(provider, videoType)
        } else {
            null
        }

        val effectiveProvider = resolved?.first ?: provider
        val resolvedServers = resolved?.second.orEmpty()
        if (resolved != null) playbackProvider = effectiveProvider

        val fallbackServers = if (
            primaryServers.isNotEmpty() || resolvedServers.isNotEmpty() || provider is IptvProvider
        ) {
            emptyList()
        } else {
            runCatching { WebSourceFallback.fallbackPlaceholders(provider.name) }
                .onFailure { Log.w("PlayerViewModel", "Impossibile preparare fallback web: ${it.message}") }
                .getOrDefault(emptyList())
        }

        val servers = (primaryServers + resolvedServers + fallbackServers).distinctBy { it.id }
        if (servers.isEmpty()) {
            _state.emit(
                State.FailedLoadingServers(
                    (primaryError as? Exception) ?: Exception("No servers found")
                )
            )
            return$launch
        }

        Log.i(
            "StreamFlixES",
            "[SERVERS LIST] -> Richiesto: ${provider.name}; effettivo: ${effectiveProvider.name}; " +
                "nativi=${primaryServers.size}, fallback italiani=${resolvedServers.size}, web=${fallbackServers.size}",
        )
        Log.i("StreamFlixES", "[SERVERS LIST] -> Found ${servers.size} servers: ${servers.joinToString { it.name }}")

        _state.emit(State.SuccessLoadingServers(servers))
    }

    fun getVideo(server: Video.Server) = viewModelScope.launch(Dispatchers.IO) {
        Log.d("PlayerViewModel", "Inizio estrazione video dal server: ${server.name}")
        _state.emit(State.LoadingVideo(server))
        try {
            val provider = UserPreferences.currentProvider ?: throw Exception("Provider non disponibile")
            val video = if (WebSourceFallback.isFallbackPlaceholder(server)) {
                val type = lastVideoType ?: throw Exception("Contenuto non disponibile per il fallback")
                WebSourceFallback.resolveFallbackVideo(server, type)
            } else {
                provider.getVideo(server)
            }
            if (video.source.isEmpty()) throw Exception("No source found")

            val currentProviderLang = provider.language
            val hasDefaultAlready = video.subtitles.any { it.default }

            if (!hasDefaultAlready && currentProviderLang != "es") {
                if (!(video.useServerSubtitleSetting && UserPreferences.serverAutoSubtitlesDisabled)) {
                    video.subtitles
                        .firstOrNull { it.label.startsWith(UserPreferences.subtitleName ?: "") }
                        ?.default = true
                }
            }

            Log.d("PlayerViewModel", "Estrazione video completata con successo")
            _state.emit(State.SuccessLoadingVideo(video, server))
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Errore estrazione video: ", e)
            _state.emit(State.FailedLoadingVideo(e, server))
        }
    }

    fun getSubtitles(videoType: Video.Type) = viewModelScope.launch(Dispatchers.IO) {
        Log.d("PlayerViewModel", "Inizio ricerca sottotitoli")
        _subtitleState.emit(SubtitleState.Loading)

        launch {
            try {
                Log.d("PlayerViewModel", "Inizio ricerca OpenSubtitles")
                val subtitles = when (videoType) {
                    is Video.Type.Episode -> {
                        OpenSubtitles.search(
                            query = videoType.tvShow.title,
                            season = videoType.season.number,
                            episode = videoType.number,
                        )
                    }
                    is Video.Type.Movie -> {
                        OpenSubtitles.search(query = videoType.title)
                    }
                }.sortedWith(compareBy({ it.languageName }, { it.subDownloadsCnt }))

                Log.d("PlayerViewModel", "Ricerca OpenSubtitles completata: ${subtitles.size} risultati")
                _subtitleState.emit(SubtitleState.SuccessOpenSubtitles(subtitles))
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Errore OpenSubtitles: ", e)
                _subtitleState.emit(SubtitleState.FailedOpenSubtitles(e))
            }
        }

        launch {
            try {
                Log.d("PlayerViewModel", "Inizio ricerca SubDL")
                val subtitles = when (videoType) {
                    is Video.Type.Episode -> {
                        SubDL.search(
                            filmName = videoType.tvShow.title,
                            seasonNumber = videoType.season.number,
                            episodeNumber = videoType.number,
                            type = "tv"
                        )
                    }
                    is Video.Type.Movie -> {
                        SubDL.search(
                            filmName = videoType.title,
                            type = "movie"
                        )
                    }
                }

                Log.d("PlayerViewModel", "Ricerca SubDL completata: ${subtitles.size} risultati")
                _subtitleState.emit(SubtitleState.SuccessSubDLSubtitles(subtitles))
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Errore SubDL: ", e)
                _subtitleState.emit(SubtitleState.FailedSubDLSubtitles(e))
            }
        }
    }

    fun downloadSubtitle(subtitle: OpenSubtitles.Subtitle) = viewModelScope.launch(Dispatchers.IO) {
        Log.d("PlayerViewModel", "Inizio download sottotitolo OpenSubtitles: ${subtitle.subFileName}")
        _subtitleState.emit(SubtitleState.DownloadingOpenSubtitle)
        try {
            val uri = OpenSubtitles.download(subtitle)
            Log.d("PlayerViewModel", "Download OpenSubtitles completato: $uri")
            _subtitleState.emit(SubtitleState.SuccessDownloadingOpenSubtitle(subtitle, uri))
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Errore download OpenSubtitles: ", e)
            _subtitleState.emit(SubtitleState.FailedDownloadingOpenSubtitle(e, subtitle))
        }
    }

    fun downloadSubDLSubtitle(subtitle: SubDL.Subtitle) = viewModelScope.launch(Dispatchers.IO) {
        Log.d("PlayerViewModel", "Inizio download sottotitolo SubDL: ${subtitle.name}")
        _subtitleState.emit(SubtitleState.DownloadingSubDLSubtitle)
        try {
            val uri = SubDL.download(subtitle)
            Log.d("PlayerViewModel", "Download SubDL completato: $uri")
            _subtitleState.emit(SubtitleState.SuccessDownloadingSubDLSubtitle(subtitle, uri))
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Errore download SubDL: ", e)
            _subtitleState.emit(SubtitleState.FailedDownloadingSubDLSubtitle(e, subtitle))
        }
    }

    sealed class State {
        data object LoadingServers : State()
        data class SuccessLoadingServers(val servers: List<Video.Server>) : State()
        data class FailedLoadingServers(val error: Exception) : State()
        data class LoadingVideo(val server: Video.Server) : State()
        data class SuccessLoadingVideo(val video: Video, val server: Video.Server) : State()
        data class FailedLoadingVideo(val error: Exception, val server: Video.Server) : State()
    }

    sealed class SubtitleState {
        data object Loading : SubtitleState()
        data class SuccessOpenSubtitles(val subtitles: List<OpenSubtitles.Subtitle>) : SubtitleState()
        data class FailedOpenSubtitles(val error: Exception) : SubtitleState()
        data object DownloadingOpenSubtitle : SubtitleState()
        data class SuccessDownloadingOpenSubtitle(val subtitle: OpenSubtitles.Subtitle, val uri: Uri) : SubtitleState()
        data class FailedDownloadingOpenSubtitle(val error: Exception, val subtitle: OpenSubtitles.Subtitle) : SubtitleState()

        data class SuccessSubDLSubtitles(val subtitles: List<SubDL.Subtitle>) : SubtitleState()
        data class FailedSubDLSubtitles(val error: Exception) : SubtitleState()
        data object DownloadingSubDLSubtitle : SubtitleState()
        data class SuccessDownloadingSubDLSubtitle(val subtitle: SubDL.Subtitle, val uri: Uri) : SubtitleState()
        data class FailedDownloadingSubDLSubtitle(val error: Exception, val subtitle: SubDL.Subtitle) : SubtitleState()
    }
    private var lastVideoType: Video.Type? = null
    private var lastId: String? = null
    fun reloadServersAfterBypass() {
        val type = lastVideoType ?: return
        val id = lastId ?: return
        getServers(type, id)
    }
}
