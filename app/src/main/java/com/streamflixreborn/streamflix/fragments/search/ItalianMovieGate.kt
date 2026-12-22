package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import android.content.Context
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidenceStore
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.providers.*
import com.streamflixreborn.streamflix.utils.AudioLanguageGuard
import com.streamflixreborn.streamflix.utils.UserPreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Only the UI-facing flow gets filtered. Keep provider pagination and its cursors intact. */
internal class ItalianMovieGate(private val context: Context?) {
    private data class Key(val name: String, val id: String, val endpoint: String)
    private data class Answer(val allowed: Boolean, val expires: Long)
    private val cache = java.util.concurrent.ConcurrentHashMap<Key,Answer>()
    private val limit = Semaphore(3)
    private fun source(movie: Movie): Provider? =
        movie.providerName?.takeIf { it.isNotBlank() }?.let { Provider.findByName(it) }
            ?: UserPreferences.currentProvider?.takeIf { movie.providerName.isNullOrBlank() || it.name == movie.providerName }

    private fun key(movie: Movie, provider: Provider) = Key(provider.name, movie.id,
        movie.providerEndpoint?.takeIf { it.isNotBlank() } ?: (provider as? EndpointManagedProvider)?.baseUrl.orEmpty())

    private fun allowed(item: AppAdapter.Item): Boolean {
        if (item is TvShow) {
            val name = item.providerName?.takeIf { it.isNotBlank() } ?: UserPreferences.currentProvider?.name
            val provider = name?.let { Provider.findByName(it) }
            if (provider is IptvProvider) return true
            val mirror = item.providerEndpoint?.takeIf { it.isNotBlank() }
                ?: name?.let { ProviderEndpointRegistry.selectedOverride(it) }.orEmpty()
            val evidence = context?.let {
                Lab186AudioEvidenceStore.get(it, name, item.id, mirror)
            } ?: Lab186AudioEvidencePolicy.Evidence.UNKNOWN
            return StrictItalianSearchPolicy.permitsOnDemand(
                evidence, Lab186AudioEvidencePolicy.explicitlySubtitleOnly(item.title, item.quality))
        }
        if (item !is Movie) return true
        val provider = source(item) ?: return false
        if (provider is IptvProvider) return true
        val answer = cache[key(item,provider)] ?: return false
        return answer.allowed && answer.expires > System.currentTimeMillis()
    }

    private suspend fun probe(movie: Movie) {
        val provider = source(movie) ?: return
        if (provider is IptvProvider || provider is TmdbProvider) return
        val key = key(movie,provider)
        if ((cache[key]?.expires ?: 0L) > System.currentTimeMillis()) return
        val result = try {
            withTimeoutOrNull(12000L) {
                val type = Video.Type.Movie(movie.id,movie.title,"",movie.poster.orEmpty(),movie.imdbId)
                ProviderEndpointRegistry.forAudioCheck(provider,movie.providerEndpoint) {
                    provider.getServers(movie.id,type).any { server ->
                        try {
                            val video = provider.getVideo(server)
                            AudioLanguageGuard.italianDeclared(video)
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { false }
                    }
                }
            } == true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
        if (cache.size > 4000) cache.entries.removeAll { it.value.expires <= System.currentTimeMillis() }
        cache[key] = Answer(result,System.currentTimeMillis() + if (result) 600000L else 60000L)
    }

    suspend fun check(state: State, publish: suspend (State) -> Unit) {
        val items = when(state) {
            is State.SuccessSearching -> state.results
            is State.SuccessGlobalSearching -> state.catalog.posters.flatMap {
                state.catalog.alternatives[GlobalCatalogMerger.identity(it)].orEmpty().ifEmpty { listOf(it) }
            }
            else -> { publish(state); return }
        }
        fun filtered(): State = when(state) {
            is State.SuccessSearching -> state.copy(results=state.results.filter(::allowed))
            is State.SuccessGlobalSearching -> {
                val alternatives = state.catalog.alternatives.mapValues { it.value.filter(::allowed) }.filterValues { it.isNotEmpty() }
                val posters = state.catalog.posters.mapNotNull { item ->
                    item.takeIf(::allowed) ?: alternatives[GlobalCatalogMerger.identity(item)]?.firstOrNull()
                }
                val groups = state.providerResults.map { group ->
                    val success = group.state as? ProviderResult.State.Success
                    if (success == null) group else group.copy(state=success.copy(results=success.results.filter(::allowed)))
                }
                state.copy(providerResults=groups,catalog=GlobalCatalogMerger.Catalog(posters,alternatives))
            }
            else -> state
        }
        val pending = items.filterIsInstance<Movie>().filter { m ->
            val p = source(m)
            p != null && p !is TmdbProvider && p !is IptvProvider && (cache[key(m,p)]?.expires ?: 0L) <= System.currentTimeMillis()
        }.distinctBy { Triple(it.providerName,it.id,it.providerEndpoint) }
        fun count(s: State) = when(s) {
            is State.SuccessSearching -> s.results.size
            is State.SuccessGlobalSearching -> s.catalog.posters.size
            else -> 0
        }
        var visible = filtered()
        if (pending.isEmpty() || count(visible)>0) publish(visible)
        else publish(if (state is State.SuccessSearching) State.Searching else State.GlobalSearching)
        for (batch in pending.chunked(3)) {
            coroutineScope { batch.map { async(Dispatchers.IO) { limit.withPermit { probe(it) } } }.awaitAll() }
            val updated = filtered()
            if (count(updated)>count(visible)) publish(updated)
            visible = updated
        }
        if (pending.isNotEmpty()) publish(visible)
    }
}
