package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import android.content.Context
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidenceStore
import com.streamflixreborn.streamflix.providers.*
import com.streamflixreborn.streamflix.utils.UserPreferences

/** Only the UI-facing flow gets filtered. Keep provider pagination and its cursors intact. */
internal class ItalianMovieGate(private val context: Context?) {
    // Match genuine audio evidence already recorded; do not resolve playable streams
    // while browsing metadata or guess dub availability from poster language.
    private fun allowed(item: AppAdapter.Item, globalCatalogue: Boolean): Boolean {
        val itemProviderName = when (item) {
            is Movie -> item.providerName
            is TvShow -> item.providerName
            else -> return true
        }?.takeIf { it.isNotBlank() }
        val name = itemProviderName ?: UserPreferences.currentProvider?.name
        val provider = name?.let { Provider.findByName(it) }
        if (provider is IptvProvider) return true
        val id = when (item) {
            is Movie -> item.id
            is TvShow -> item.id
            else -> return true
        }
        val endpoint = when (item) {
            is Movie -> item.providerEndpoint
            is TvShow -> item.providerEndpoint
            else -> null
        }
        val explicitSource = globalCatalogue && itemProviderName != null
        val mirror = StrictItalianSearchPolicy.evidenceEndpoint(
            explicitSource, endpoint,
            if (!explicitSource) name?.let { ProviderEndpointRegistry.selectedOverride(it) } else null)
        val title = when (item) { is Movie -> item.title; is TvShow -> item.title; else -> "" }
        val quality = when (item) { is Movie -> item.quality; is TvShow -> item.quality; else -> null }
        val evidence = context?.let { Lab186AudioEvidenceStore.get(it, name, id, mirror) }
            ?: Lab186AudioEvidencePolicy.Evidence.UNKNOWN
        return StrictItalianSearchPolicy.permitsOnDemand(
            evidence, Lab186AudioEvidencePolicy.explicitlySubtitleOnly(title, quality))
    }

    suspend fun check(state: State, publish: suspend (State) -> Unit) {
        fun filtered(): State = when(state) {
            is State.SuccessSearching -> state.copy(results=state.results.filter { allowed(it, false) })
            is State.SuccessGlobalSearching -> {
                val alternatives = state.catalog.alternatives.mapValues { it.value.filter { item -> allowed(item, true) } }.filterValues { it.isNotEmpty() }
                val posters = state.catalog.posters.mapNotNull { item ->
                    item.takeIf { allowed(it, true) } ?: alternatives[GlobalCatalogMerger.identity(item)]?.firstOrNull()
                }
                val groups = state.providerResults.map { group ->
                    val success = group.state as? ProviderResult.State.Success
                    if (success == null) group else group.copy(state=success.copy(results=success.results.filter { allowed(it, true) }))
                }
                state.copy(providerResults=groups,catalog=GlobalCatalogMerger.Catalog(posters,alternatives))
            }
            else -> state
        }
        publish(filtered())
    }
}
