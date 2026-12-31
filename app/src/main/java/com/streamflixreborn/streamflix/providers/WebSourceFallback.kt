package com.streamflixreborn.streamflix.providers

import android.net.Uri
import android.util.Log
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.format
import java.text.Normalizer
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

object WebSourceFallback {
    private const val TAG = "WebSourceFallback"
    private const val PLACEHOLDER_PREFIX = "visionflix-fallback://"

    suspend fun searchFallback(
        query: String,
        excludeProviderName: String? = null,
    ): List<AppAdapter.Item> {
        if (query.isBlank()) return emptyList()
        val providers = configuredProviders(excludeProviderName)
        if (providers.isEmpty()) return emptyList()

        val providerResults = coroutineScope {
            providers.map { provider ->
                async(Dispatchers.IO) {
                    withTimeoutOrNull(9_000L) {
                        runCatching { provider.search(query, 1) }
                            .getOrElse {
                                Log.w(TAG, "Search failed on ${provider.name}: ${it.message}")
                                emptyList()
                            }
                            .mapNotNull { item ->
                                when (item) {
                                    is Movie -> item.apply { providerName = provider.name }
                                    is TvShow -> item.apply { providerName = provider.name }
                                    else -> null
                                }
                            }
                    }.orEmpty()
                }
            }.awaitAll()
        }

        // One visible poster per title/year. The alternative providers remain
        // available to the playback fallback engine and are tried if needed.
        val seen = linkedSetOf<String>()
        return buildList {
            providerResults.flatten().forEach { item ->
                val key = canonicalKey(item)
                if (seen.add(key)) add(item)
            }
        }
    }

    internal class TvReader(val provider: Provider, val endpoint: String?, val server: Video.Server) {
        suspend fun play(): Video = withTimeoutOrNull(18_000L) {
            ProviderEndpointRegistry.forAudioCheck(provider,endpoint) { provider.getVideo(server) }
        } ?: throw Exception("Tempo scaduto per il lettore")
    }

    internal suspend fun tvAlternatives(origin: String, movie: Video.Type.Movie,
        readers: MutableMap<String,TvReader>, report: (String) -> Unit): List<Video.Server> = coroutineScope {
        val sources = configuredProviders(origin, "it", refresh = false)
            .filter { it.name != origin && com.streamflixreborn.streamflix.fragments.search.StrictItalianSearchPolicy.italianCatalogue(it.language) }
            .distinctBy { it.name }
        val results = sources.map { provider -> async(Dispatchers.IO) {
            try {
                val endpoint = (provider as? EndpointManagedProvider)?.baseUrl
                ProviderEndpointRegistry.forAudioCheck(provider,endpoint) {
                    val item = findBestMatch(provider,movie,true) as? Movie ?: return@forAudioCheck emptyList<Video.Server>()
                    val adapted = movie.copy(id=item.id,title=item.title,
                        releaseDate=item.released?.format("yyyy-MM-dd") ?: movie.releaseDate,
                        poster=item.poster ?: movie.poster, imdbId=item.imdbId ?: movie.imdbId)
                    val available = withTimeoutOrNull(18_000L) { provider.getServers(item.id,adapted) }
                        ?: throw Exception("Tempo scaduto")
                    if (available.isEmpty()) report(provider.name + " · nessun lettore")
                    available.distinctBy { it.id to it.src }.mapIndexed { index, server ->
                        val key = PLACEHOLDER_PREFIX + Uri.encode(provider.name) + "/" + index
                        readers[key] = TvReader(provider,endpoint,server)
                        Video.Server(id=key,name="Alternativa · " + provider.name + " · " + (index+1))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
              catch (e: Exception) {
                report(provider.name + " · " + Lab203Player.diagnostic(e))
                emptyList()
            }
        } }.awaitAll()
        report("Provider consultati " + sources.size + " · con lettori " + results.count { it.isNotEmpty() })
        results.flatten()
    }

    suspend fun fallbackPlaceholders(excludeProviderName: String? = null, type: Video.Type? = null, matches: MutableMap<String,AppAdapter.Item>? = null): List<Video.Server> {
        val providers = if (com.streamflixreborn.streamflix.providers.TvProviderProfile.supported && type is Video.Type.Movie)
            configuredProviders(excludeProviderName, targetLanguage = "it", refresh = false)
        else configuredProviders(excludeProviderName, refresh = false)
            .sortedBy { when (it.name) { "CB01" -> 0; "StreamingCommunity" -> 1; else -> 2 } }
        val movieSearch = type is Video.Type.Movie && type.searchItalianCatalogues
        val sources = if (movieSearch) italianFilmProviders() else providers
        val candidates = if (type == null) sources else coroutineScope {
            sources.map { provider -> async(Dispatchers.IO) {
                try {
                    findBestMatch(provider,type)?.let { item -> matches?.put(provider.name,item); provider }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                  catch (_: Exception) { null }
            } }.awaitAll().filterNotNull()
        }
        return candidates.map { provider ->
            Video.Server(
                id = PLACEHOLDER_PREFIX + Uri.encode(provider.name),
                name = "Alternativa · ${provider.name}",
            )
        }
    }

    fun isFallbackPlaceholder(server: Video.Server): Boolean =
        server.id.startsWith(PLACEHOLDER_PREFIX)

    suspend fun resolveFallbackVideo(
        placeholder: Video.Server,
        videoType: Video.Type,
        matches: Map<String,AppAdapter.Item> = emptyMap(),
    ): Video {
        val providerName = Uri.decode(placeholder.id.removePrefix(PLACEHOLDER_PREFIX))
        val eligible = if (videoType is Video.Type.Movie && videoType.searchItalianCatalogues) italianFilmProviders()
        else if (com.streamflixreborn.streamflix.providers.TvProviderProfile.supported && videoType is Video.Type.Movie)
            configuredProviders(targetLanguage = "it", refresh = false) else configuredProviders(refresh=false)
        val provider = eligible.firstOrNull { it.name == providerName }
            ?: throw Exception("Fonte alternativa non più disponibile: $providerName")

        val match = matches[providerName] ?: findBestMatch(provider, videoType)
            ?: throw Exception("${provider.name}: contenuto non trovato")

        val (contentId, adaptedType) = when (videoType) {
            is Video.Type.Movie -> {
                val movie = match as Movie
                movie.id to videoType.copy(
                    id = movie.id,
                    title = movie.title,
                    releaseDate = movie.released?.format("yyyy-MM-dd") ?: videoType.releaseDate,
                    poster = movie.poster ?: videoType.poster,
                    imdbId = movie.imdbId ?: videoType.imdbId,
                )
            }

            is Video.Type.Episode -> {
                val show = match as TvShow
                val details = runCatching { provider.getTvShow(show.id) }.getOrElse { show }
                val season = details.seasons.firstOrNull { it.number == videoType.season.number }
                    ?: throw Exception("${provider.name}: stagione ${videoType.season.number} non trovata")
                val episode = provider.getEpisodesBySeason(season.id)
                    .firstOrNull { it.number == videoType.number }
                    ?: throw Exception("${provider.name}: episodio ${videoType.number} non trovato")

                episode.id to videoType.copy(
                    id = episode.id,
                    title = episode.title ?: videoType.title,
                    poster = episode.poster ?: videoType.poster,
                    overview = episode.overview ?: videoType.overview,
                    tvShow = videoType.tvShow.copy(
                        id = details.id,
                        title = details.title,
                        poster = details.poster ?: videoType.tvShow.poster,
                        banner = details.banner ?: videoType.tvShow.banner,
                        releaseDate = details.released?.format("yyyy-MM-dd") ?: videoType.tvShow.releaseDate,
                        imdbId = details.imdbId ?: videoType.tvShow.imdbId,
                    ),
                    season = videoType.season.copy(title = season.title ?: videoType.season.title),
                )
            }
        }

        val servers = withTimeoutOrNull(12_000L) {
            provider.getServers(contentId, adaptedType)
        }.orEmpty()

        if (servers.isEmpty()) throw Exception("${provider.name}: nessun server disponibile")

        var lastError: Throwable? = null
        for (server in servers) {
            val video = runCatching {
                withTimeoutOrNull(15_000L) {
                    val candidate = provider.getVideo(server)
                    if (videoType is Video.Type.Movie &&
                        com.streamflixreborn.streamflix.fragments.player.ItalianMoviePlayback.enabled(com.streamflixreborn.streamflix.StreamFlixApp.instance))
                        com.streamflixreborn.streamflix.utils.AudioLanguageGuard.requireCompatibleAudio(candidate,"it")
                    candidate
                }
                    ?: throw Exception("Timeout server ${server.name}")
            }.onFailure { lastError = it }.getOrNull()

            if (video != null && video.source.isNotBlank()) {
                Log.i(TAG, "Fallback OK: ${provider.name} / ${server.name}")
                return video
            }
        }

        throw Exception(
            "${provider.name}: tutti i server hanno fallito${lastError?.message?.let { " ($it)" } ?: ""}",
        )
    }

    private fun italianFilmProviders(): List<Provider> = Provider.providers.keys.filter { provider ->
        provider !is TmdbProvider && provider !is IptvProvider && Provider.supportsMovies(provider) &&
            com.streamflixreborn.streamflix.fragments.search.StrictItalianSearchPolicy.italianCatalogue(provider.language) &&
            (provider !== AdaptiveCinemaProvider || AdaptiveCinemaProvider.available())
    }

    suspend fun configuredProviders(
        excludeProviderName: String? = null,
        targetLanguage: String? = UserPreferences.currentProvider?.language,
        refresh: Boolean = true,
    ): List<Provider> {
        val entries = if (refresh) ProviderEndpointRegistry.refreshIfNeeded(Provider.providers.keys)
            else ProviderEndpointRegistry.cachedRemoteEntries()
        val result = linkedMapOf<String, Provider>()

        entries.filter { it.enabled && it.healthy && (it.engineName != AdaptiveCinemaProvider.name || AdaptiveCinemaProvider.ready(it.url)) }.forEach { entry ->
            val provider = Provider.providers.keys.firstOrNull { it.name == entry.engineName }
                ?: return@forEach
            if (provider is IptvProvider || provider is TmdbProvider) return@forEach
            if (targetLanguage != null && provider.language != targetLanguage) return@forEach
            if (provider.name == excludeProviderName) return@forEach
            result.putIfAbsent(provider.name, provider)
        }

        if (targetLanguage == "it") {
            Provider.providers.keys
                .filter { it !is IptvProvider && it !is TmdbProvider &&
                    it.language == "it" && it !== AdaptiveCinemaProvider && it.name != excludeProviderName }
                .forEach { result.putIfAbsent(it.name,it) }

            // CineSearch feed entries are a complete engine catalogue, not merely
            // healthy endpoint results. Keep every mapped engine selectable so the
            // updater and its own extractor can be tested independently.
            if (com.streamflixreborn.streamflix.providers.TvProviderProfile.supported &&
                TvProviderProfile.current() == TvEngineGroupPolicy.Mode.CINESEARCH) {
                CineSearchProviderCatalog.providers().forEach { provider ->
                    if (provider !is IptvProvider && provider !is TmdbProvider &&
                        provider !== AdaptiveCinemaProvider && provider.name != excludeProviderName) {
                        result.putIfAbsent(provider.name, provider)
                    }
                }
            }
        }
        return result.values.toList()
    }

    private suspend fun findBestMatch(provider: Provider, videoType: Video.Type, broaden: Boolean = false): AppAdapter.Item? {
        val targetTitle = when (videoType) {
            is Video.Type.Movie -> videoType.title
            is Video.Type.Episode -> videoType.tvShow.title
        }
        val targetYear = when (videoType) {
            is Video.Type.Movie -> videoType.releaseDate.take(4).toIntOrNull()
            is Video.Type.Episode -> videoType.tvShow.releaseDate?.take(4)?.toIntOrNull()
        }
        val clean = Lab201Playback.title(targetTitle)
        val targetNormalized = normalizeTitle(clean)

        val results = if (broaden) withTimeoutOrNull(12_000L) {
            val first = provider.search(clean,1)
            val simplified = clean.replace(Regex("[^\\p{L}\\p{N}]+")," ").trim()
            if (first.filterIsInstance<Movie>().any { normalizeTitle(Lab201Playback.title(it.title)) == targetNormalized } ||
                simplified.isBlank() || simplified == clean) first
            else first + withTimeoutOrNull(3500L) { provider.search(simplified,1) }.orEmpty()
        } ?: throw Exception("Tempo scaduto") else withTimeoutOrNull(9_000L) { provider.search(clean, 1) }.orEmpty()
        if (videoType is Video.Type.Movie && videoType.searchItalianCatalogues) {
            return results.filterIsInstance<Movie>().firstOrNull { candidate ->
                val candidateId = candidate.imdbId?.takeIf { it.isNotBlank() }
                val requestedId = videoType.imdbId?.takeIf { it.isNotBlank() }
                if (requestedId != null && candidateId != null) {
                    requestedId == candidateId
                } else {
                    val titleMatches = targetNormalized.isNotEmpty() &&
                        normalizeTitle(Lab201Playback.title(candidate.title)) == targetNormalized
                    titleMatches && targetYear != null &&
                        (candidate.released ?: provider.getMovie(candidate.id).released)?.get(Calendar.YEAR) == targetYear
                }
            }
        }
        return results
            .filter {
                when (videoType) {
                    is Video.Type.Movie -> it is Movie
                    is Video.Type.Episode -> it is TvShow
                }
            }
            .map { item ->
                val title = when (item) {
                    is Movie -> item.title
                    is TvShow -> item.title
                    else -> ""
                }
                val year = when (item) {
                    is Movie -> item.released?.get(Calendar.YEAR)
                    is TvShow -> item.released?.get(Calendar.YEAR)
                    else -> null
                }
                val normalized = normalizeTitle(Lab201Playback.title(title))
                val score = when {
                    normalized.isBlank() || targetNormalized.isBlank() -> 0
                    targetYear != null && year != null && kotlin.math.abs(year-targetYear)>1 -> 0
                    normalized == targetNormalized && targetYear != null && year == targetYear -> 100
                    normalized == targetNormalized -> 90
                    targetYear != null && year == targetYear &&
                        (normalized.contains(targetNormalized) || targetNormalized.contains(normalized)) -> 75
                    else -> 0
                }
                item to score
            }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun canonicalKey(item: AppAdapter.Item): String = when (item) {
        is Movie -> "movie|${normalizeTitle(item.title)}|${item.released?.get(Calendar.YEAR) ?: ""}"
        is TvShow -> "tv|${normalizeTitle(item.title)}|${item.released?.get(Calendar.YEAR) ?: ""}"
        else -> item.toString()
    }

    private fun normalizeTitle(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "")
}