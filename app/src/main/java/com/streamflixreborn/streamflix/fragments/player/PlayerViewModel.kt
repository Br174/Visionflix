package com.streamflixreborn.streamflix.fragments.player

import com.streamflixreborn.streamflix.providers.Lab204Guarda
import android.net.Uri
import com.streamflixreborn.streamflix.providers.Lab202Scope
import com.streamflixreborn.streamflix.providers.ProviderEndpointRegistry
import com.streamflixreborn.streamflix.providers.EndpointManagedProvider
import com.streamflixreborn.streamflix.providers.Lab200Sources
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.providers.IptvProvider
import com.streamflixreborn.streamflix.providers.WebSourceFallback
import com.streamflixreborn.streamflix.utils.CustomTabHelper
import com.streamflixreborn.streamflix.utils.EpisodeManager
import com.streamflixreborn.streamflix.utils.OpenSubtitles
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.AudioLanguageGuard
import com.streamflixreborn.streamflix.utils.format
import kotlinx.coroutines.ensureActive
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

    private val _subtitleState = MutableSharedFlow<SubtitleState>()
    val subtitleState: SharedFlow<SubtitleState> = _subtitleState

    private val _playPreviousOrNextEpisode = MutableSharedFlow<Video.Type.Episode>()
    val playPreviousOrNextEpisode: SharedFlow<Video.Type.Episode> = _playPreviousOrNextEpisode
    private var videoJob: kotlinx.coroutines.Job? = null
    private var lookupJob: kotlinx.coroutines.Job? = null
    private var matches = java.util.concurrent.ConcurrentHashMap<String,com.streamflixreborn.streamflix.adapters.AppAdapter.Item>()

    private val origin = UserPreferences.currentProvider

    // The catalogue-only fallback is allowed only when the origin really is TMDb/DMDB.
    // A concrete provider must always get the first attempt inside its own catalogue.
    private val searchItalianCatalogues = com.streamflixreborn.streamflix.providers.TvProviderProfile.supported &&
        (videoType as? Video.Type.Movie)?.searchItalianCatalogues == true &&
        origin !is com.streamflixreborn.streamflix.providers.TmdbProvider
    val italianCatalogueOrigin: Boolean get() = origin is com.streamflixreborn.streamflix.providers.TmdbProvider ||
        searchItalianCatalogues || origin?.let {
        it !is com.streamflixreborn.streamflix.providers.TmdbProvider &&
            com.streamflixreborn.streamflix.fragments.search.StrictItalianSearchPolicy.italianCatalogue(it.language)
    } == true
    private val address = (origin as? EndpointManagedProvider)?.baseUrl
    internal val communityTv = com.streamflixreborn.streamflix.BuildConfig.APP_LAYOUT in listOf("tv", "mobile") &&
        origin is com.streamflixreborn.streamflix.providers.StreamingCommunityProvider &&
        origin.language == "it"
    private val audioEvidenceMirror = origin?.name?.let { ProviderEndpointRegistry.selectedOverride(it) }.orEmpty()
    val originLabel = Lab202Scope.label(origin?.name ?: "Provider",address)
    var externalOnly = false
        private set
    private val aggregate = Lab202Scope.automatic(origin is com.streamflixreborn.streamflix.providers.TmdbProvider,origin?.language.orEmpty())
    @Volatile var webPlayerUrl:String?=null
        private set
    @Volatile private var tvReaders = java.util.concurrent.ConcurrentHashMap<String,WebSourceFallback.TvReader>()
    private val outcomes = java.util.concurrent.CopyOnWriteArrayList<String>()
    fun details(): String = outcomes.distinct().takeLast(5).joinToString("\n")
    /** Record actual selected track evidence only for the original direct item, not an external/aggregate source. */
    internal fun recordConfirmedItalianAudio(server: Video.Server?) {
        val provider = origin ?: return
        val id = lastId ?: return
        if (searchItalianCatalogues || lastVideoType !is Video.Type.Movie || aggregate || externalOnly || server == null ||
            Lab202Scope.external(server) || WebSourceFallback.isFallbackPlaceholder(server)) return
        viewModelScope.launch(Dispatchers.IO) {
            com.streamflixreborn.streamflix.utils.Lab186AudioEvidenceStore.remember(
                com.streamflixreborn.streamflix.StreamFlixApp.instance, provider.name, id, audioEvidenceMirror,
                com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy.Evidence.ITALIAN)
        }
    }

    fun retryNative() {
        if (canAsk) getServers(lastVideoType ?: return,lastId ?: return)
    }
    val canAsk get() = !aggregate && origin != null && origin !is IptvProvider && !externalOnly

    fun searchElsewhere() {
        if (!canAsk) return
        getServers(lastVideoType ?: return,lastId ?: return,true)
    }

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
    fun playPreviousEpisode() =
        playEpisode(Direction.PREVIOUS)

    fun playNextEpisode() =
        playEpisode(Direction.NEXT)

    fun autoplayNextEpisode() {
        if (UserPreferences.autoplay) {
            playEpisode(Direction.NEXT)
        }
    }
    fun playEpisode(episode: Video.Type.Episode) {
        getServers(episode, episode.id)
        getSubtitles(episode)
    }

    private fun getServers(videoType: Video.Type, id: String, elsewhere: Boolean = false) {
        externalOnly = elsewhere || searchItalianCatalogues
        webPlayerUrl=null
        outcomes.clear()
        lookupJob?.cancel()
        videoJob?.cancel()
        val found = java.util.concurrent.ConcurrentHashMap<String,com.streamflixreborn.streamflix.adapters.AppAdapter.Item>()
        matches = found
        val sessionReaders = java.util.concurrent.ConcurrentHashMap<String,WebSourceFallback.TvReader>()
        tvReaders = sessionReaders
        lookupJob = viewModelScope.launch(Dispatchers.IO) {
        Log.d("PlayerViewModel", "Inizio ricerca server per ID: $id")
        lastVideoType = videoType
        lastId = id
        _state.emit(State.LoadingServers)

        val provider = origin
        if (searchItalianCatalogues) {
            val candidates = try {
                WebSourceFallback.fallbackPlaceholders(type = videoType, matches = found)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.emit(State.FailedLoadingServers(e))
                return@launch
            }
            if (candidates.isEmpty()) {
                _state.emit(State.FailedLoadingServers(Exception("Film non disponibile nei provider italiani.")))
            } else {
                _state.emit(State.SuccessLoadingServers(candidates))
            }
            return@launch
        }
        if (provider == null) {
            _state.emit(State.FailedLoadingServers(Exception("Provider non disponibile")))
            return@launch
        }

        if (com.streamflixreborn.streamflix.providers.TvProviderProfile.supported && videoType is Video.Type.Movie && !italianCatalogueOrigin) {
            val message = if (provider is com.streamflixreborn.streamflix.providers.TmdbProvider)
                "TMDb offre informazioni, non un flusso video autorizzato. Apri Dove guardare in Italia nella scheda del film."
            else "Questa fonte non è identificata come catalogo italiano."
            _state.emit(State.FailedLoadingServers(Exception(message)))
            return@launch
        }
        var primaryError: Throwable? = null
        var servers = try {
            val native: suspend () -> List<Video.Server> = {
                ProviderEndpointRegistry.forAudioCheck(provider,address) {
                    // Keep the address of this playback session for both lookups.
                    if (provider is EndpointManagedProvider &&
                        !provider.name.startsWith("StreamingCommunity", ignoreCase = true)) {
                        try {
                            ProviderEndpointRegistry.refreshIfNeeded(listOf(provider))
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Log.w("StreamFlixES", "Provider endpoint refresh failed")
                        }
                    }
                    try {
                        if (provider.name.startsWith("StreamingCommunity", ignoreCase = true)) {
                            provider.getServers(id, videoType)
                        } else {
                            ProviderEndpointRegistry.forAudioCheck(provider,address) {
                                provider.getServers(id, videoType)
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { if (aggregate) emptyList() else throw e }
                }
            }
            val others: suspend () -> List<Video.Server> = {
                if (elsewhere && videoType is Video.Type.Movie && com.streamflixreborn.streamflix.providers.TvProviderProfile.supported) {
                    WebSourceFallback.tvAlternatives(provider.name,videoType,sessionReaders) {
                        if (tvReaders === sessionReaders) outcomes.add(it)
                    }
                } else try { WebSourceFallback.fallbackPlaceholders(provider.name,if (aggregate) null else videoType,found) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            }

            // Streamflix fast path: TMDB exposes its native extractor first.
            // Only if that path returns no server do we build cross-provider fallbacks.
            if (aggregate && !elsewhere) {
                val direct = Lab202Scope.allowed(native(), false)
                if (direct.isNotEmpty()) {
                    direct
                } else {
                    externalOnly = true
                    Lab202Scope.allowed(others(), true)
                }
            } else {
                Lab202Scope.collect(elsewhere, aggregate, native, others)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (e: Exception) { primaryError = e; emptyList() }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (servers.isEmpty() && !elsewhere && !aggregate && !searchItalianCatalogues) {
            // Provider-first policy: stop on the selected provider.
            // Cross-provider search is started only after an explicit user action.
            Log.i("StreamFlixES", "[SERVERS LIST] -> No native result; waiting for explicit external search")
        }

        if (servers.isEmpty()) {
            _state.emit(
                State.FailedLoadingServers(
                    Exception(when {
                        elsewhere -> "Nessun lettore disponibile sugli altri provider."
                        primaryError != null -> com.streamflixreborn.streamflix.providers.Lab203Player.diagnostic(requireNotNull(primaryError))
                        else -> "Nessun lettore trovato per questo titolo o episodio."
                    })
                )
            )
            return@launch
        }

        Log.i(
            "StreamFlixES",
            "[SERVERS LIST] -> Provider: ${provider.name}; altri=$elsewhere, risultati=${servers.size}",
        )
        Log.i("StreamFlixES", "[SERVERS LIST] -> Found ${servers.size} servers: ${servers.joinToString { it.name }}")

        _state.emit(State.SuccessLoadingServers(servers))
        }
    }

    fun getVideo(server: Video.Server) {
        videoJob?.cancel()
        videoJob = viewModelScope.launch(Dispatchers.IO) {
        Log.d("PlayerViewModel", "Inizio estrazione video dal server: ${server.name}")
        _state.emit(State.LoadingVideo(server))
        try {
            val provider = origin ?: throw Exception("Provider non disponibile")
            if (com.streamflixreborn.streamflix.providers.TvProviderProfile.supported && lastVideoType is Video.Type.Movie && !italianCatalogueOrigin)
                throw Exception("Sorgente film non italiana")
            require(aggregate || Lab202Scope.external(server) == externalOnly)
            val resolvedVideo = if ((externalOnly || aggregate) && WebSourceFallback.isFallbackPlaceholder(server)) {
                val type = lastVideoType ?: throw Exception("Contenuto non disponibile per il fallback")
                tvReaders[server.id]?.play() ?: WebSourceFallback.resolveFallbackVideo(server, type, matches)
            } else {
                if (!communityTv && provider.name.startsWith("StreamingCommunity", ignoreCase = true)) {
                    provider.getVideo(server)
                } else {
                    ProviderEndpointRegistry.forAudioCheck(provider,address) { provider.getVideo(server) }
                }
            }
            val video = resolvedVideo.copy(type=com.streamflixreborn.streamflix.providers.Lab209Compatibility.mime(resolvedVideo.source,resolvedVideo.type))
            if (video.source.isBlank()) throw Exception("Il lettore non ha restituito un indirizzo video")

            if (lastVideoType is Video.Type.Movie) {
                if (ItalianMoviePlayback.enabled(com.streamflixreborn.streamflix.StreamFlixApp.instance))
                    AudioLanguageGuard.requireCompatibleAudio(video, "it")
            } else AudioLanguageGuard.requireCompatibleAudio(video, provider.language)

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
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            _state.emit(State.SuccessLoadingVideo(video, server))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Errore estrazione video: ", e)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val host = tvReaders[server.id]?.provider?.name ?: if (communityTv && !externalOnly) {
                val http = generateSequence<Throwable>(e) { it.cause }.take(6)
                    .filterIsInstance<retrofit2.HttpException>().firstOrNull()
                val responseHost = http?.response()?.raw()?.request?.url?.host
                listOfNotNull(server.name, responseHost).joinToString(" · ")
            } else runCatching { java.net.URI(server.src).host }.getOrNull() ?: "Lettore"
            if(canAsk) com.streamflixreborn.streamflix.providers.Lab210Page.offer(server.src,externalOnly,e)?.let { webPlayerUrl=it }
            outcomes.add(host + " · " + com.streamflixreborn.streamflix.providers.Lab203Player.diagnostic(e))
            _state.emit(State.FailedLoadingVideo(e, server))
        }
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
    fun guardaPage():String? {
        if (!canAsk || origin !== com.streamflixreborn.streamflix.providers.GuardaFlixProvider) return null
        return Lab204Guarda.titlePage(lastId)
    }
    fun originalWebPage():String? =
        if(canAsk && origin === com.streamflixreborn.streamflix.providers.ToonItaliaProvider)
            com.streamflixreborn.streamflix.providers.Lab211Web.original(lastId,address)
        else null

    private var lastId: String? = null
    fun reloadServersAfterBypass() {
        val type = lastVideoType ?: return
        val id = lastId ?: return
        getServers(type, id)
    }
}
