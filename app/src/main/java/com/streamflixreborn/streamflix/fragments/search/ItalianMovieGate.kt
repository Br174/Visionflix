package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import android.content.Context
import android.util.Log
import com.streamflixreborn.streamflix.BuildConfig
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidenceStore
import com.streamflixreborn.streamflix.providers.*
import com.streamflixreborn.streamflix.utils.UserPreferences

/** Only the UI-facing flow gets filtered. Keep provider pagination and its cursors intact. */
internal class ItalianMovieGate(private val context: Context?,
                                private val tvLayout: Boolean = BuildConfig.APP_LAYOUT == "tv") {
    // Match genuine audio evidence already recorded; do not resolve playable streams
    // while browsing metadata or guess dub availability from poster language.
    private fun allowed(item: AppAdapter.Item, globalCatalogue: Boolean, localProviderName: String?, confirmedOnly: Boolean = false,
                        audioMode: AdvancedSearchFilters.ItalianFilter = AdvancedSearchFilters.ItalianFilter.YES): Boolean {
        val itemProviderName = when (item) {
            is Movie -> item.providerName
            is TvShow -> item.providerName
            else -> return true
        }?.takeIf { it.isNotBlank() }
        val name = itemProviderName ?: if (globalCatalogue) null else localProviderName ?: UserPreferences.currentProvider?.name
        val tv = tvSearch() || (!globalCatalogue && BuildConfig.APP_LAYOUT == "mobile" &&
            audioMode == AdvancedSearchFilters.ItalianFilter.YES && !confirmedOnly)
        if (tv && StrictItalianSearchPolicy.localItalianMetadataCatalogue(name, globalCatalogue, confirmedOnly)) return true
        val provider = name?.let { Provider.findByName(it) }
            ?: if (!globalCatalogue) UserPreferences.currentProvider?.takeIf {
                it.name == localProviderName && (name == null || name.equals(it.name, true))
            } else null
        if (provider is IptvProvider && (!tv || item !is Movie)) return true
        val italianSource = provider != null && provider !is TmdbProvider && StrictItalianSearchPolicy.italianCatalogue(provider.language)
        if (tv && !globalCatalogue && StrictItalianSearchPolicy.italianMetadataCatalogue(provider is TmdbProvider, provider?.language, confirmedOnly)) return true
        if (tv && !italianSource) return false
        // ALL genuinely disables the audio restriction, including evidence-store
        // access. SOURCE eligibility stays separate and is never bypassed.
        if (tv && audioMode == AdvancedSearchFilters.ItalianFilter.ALL) return !confirmedOnly
        if (tv && audioMode == AdvancedSearchFilters.ItalianFilter.NO) {
            val title = when (item) { is Movie -> item.title; is TvShow -> item.title; else -> "" }
            val quality = when (item) { is Movie -> item.quality; is TvShow -> item.quality; else -> null }
            return !confirmedOnly && StrictItalianSearchPolicy.originalEdition(title, quality)
        }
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
        if (tv) {
            val classified = Lab186AudioEvidencePolicy.catalogueEvidence(evidence, title, quality)
            if (confirmedOnly) return italianSource && classified == Lab186AudioEvidencePolicy.Evidence.ITALIAN
            return StrictItalianSearchPolicy.permitsItalianCatalogue(italianSource, classified)
        }
        return StrictItalianSearchPolicy.permitsOnDemand(
            evidence, Lab186AudioEvidencePolicy.explicitlySubtitleOnly(title, quality))
    }

    private fun tvSearch() = tvLayout

    fun hasVisible(items: List<AppAdapter.Item>, globalCatalogue: Boolean, localProviderName: String? = null,
                   audioMode: AdvancedSearchFilters.ItalianFilter = AdvancedSearchFilters.ItalianFilter.YES): Boolean =
        items.any { allowed(it, globalCatalogue, localProviderName, audioMode = audioMode) }

    suspend fun check(state: State, localProviderName: String? = null,
                      audioMode: AdvancedSearchFilters.ItalianFilter = AdvancedSearchFilters.ItalianFilter.YES,
                      publish: suspend (State) -> Unit) {
        fun filtered(): State = when(state) {
            is State.SuccessSearching -> state.copy(results=state.results.filter { allowed(it, false, localProviderName, audioMode = audioMode) })
            is State.SuccessGlobalSearching -> {
                val alternatives = state.catalog.alternatives.mapValues { it.value.filter { item -> allowed(item, true, null, audioMode = audioMode) } }.filterValues { it.isNotEmpty() }
                val posters = state.catalog.posters.mapNotNull { item ->
                    val candidates = alternatives[GlobalCatalogMerger.identity(item)].orEmpty()
                    if (tvSearch() && audioMode == AdvancedSearchFilters.ItalianFilter.YES) candidates.firstOrNull { allowed(it, true, null, confirmedOnly = true, audioMode = audioMode) }
                        ?: item.takeIf { allowed(it, true, null, audioMode = audioMode) } ?: candidates.firstOrNull()
                    else item.takeIf { allowed(it, true, null, audioMode = audioMode) } ?: candidates.firstOrNull()
                }
                val groups = state.providerResults.map { group ->
                    val success = group.state as? ProviderResult.State.Success
                    if (success == null) group else group.copy(state=success.copy(results=success.results.filter { allowed(it, true, null, audioMode = audioMode) }))
                }
                state.copy(providerResults=groups,catalog=GlobalCatalogMerger.Catalog(posters,alternatives))
            }
            else -> state
        }
        val output = filtered()
        if (tvSearch() && state is State.SuccessSearching && output is State.SuccessSearching)
            Log.d("ItalianCatalogue", "local candidates=${state.results.size} visible=${output.results.size}")
        if (tvSearch() && state is State.SuccessGlobalSearching && output is State.SuccessGlobalSearching)
            Log.d("ItalianCatalogue", "global candidates=${state.catalog.posters.size} visible=${output.catalog.posters.size}")
        publish(output)
    }
}

