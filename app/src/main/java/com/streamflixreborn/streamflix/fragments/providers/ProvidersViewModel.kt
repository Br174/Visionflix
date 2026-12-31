package com.streamflixreborn.streamflix.fragments.providers

import android.util.Log
import com.streamflixreborn.streamflix.providers.AdaptiveCinemaProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.models.Provider as ModelProvider
import com.streamflixreborn.streamflix.providers.Provider
import com.streamflixreborn.streamflix.providers.ProviderEndpointRegistry
import com.streamflixreborn.streamflix.providers.TmdbProvider
import com.streamflixreborn.streamflix.utils.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class ProvidersViewModel : ViewModel() {

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: Flow<State> = _state

    sealed class State {
        data object Loading : State()
        data class SuccessLoading(val items: List<AppAdapter.Item>) : State()
        data class FailedLoading(val error: Exception) : State()
    }

    init {
        if (com.streamflixreborn.streamflix.providers.TvProviderProfile.current() ==
            com.streamflixreborn.streamflix.providers.TvEngineGroupPolicy.Mode.CINESEARCH) {
            com.streamflixreborn.streamflix.providers.TvProviderProfile.prepareCatalogueLanguage(
                com.streamflixreborn.streamflix.StreamFlixApp.instance)
        }
        getProviders(UserPreferences.providerLanguage)
    }

    fun getProviders(language: String? = null) = viewModelScope.launch(Dispatchers.IO) {
        _state.emit(State.Loading)

        try {
            fun render(remoteEntries: List<ProviderEndpointRegistry.RemoteEntry>): State.SuccessLoading {
                val cineMode = com.streamflixreborn.streamflix.providers.TvProviderProfile.current() == com.streamflixreborn.streamflix.providers.TvEngineGroupPolicy.Mode.CINESEARCH
                val selectedLanguage = language
                val isFavoritesFilter = selectedLanguage == "favorites"
                val favorites = UserPreferences.favoriteProviders

                val providerKeys = if (cineMode) Provider.registryProviders.keys else Provider.providers.keys
                val providers = providerKeys.filter { it !== AdaptiveCinemaProvider || AdaptiveCinemaProvider.manualReady() }
                    .filter {
                        if (isFavoritesFilter) {
                            favorites.contains(it.name)
                        } else {
                            selectedLanguage == null || it.language == selectedLanguage
                        }
                    }
                    .sortedBy { it.name }
                    .toMutableList()

                if (cineMode) {
                    val tmdbName = "TMDb (${getLanguageDisplayName("it")})"
                    if (!isFavoritesFilter || favorites.contains(tmdbName)) providers.add(TmdbProvider("it"))
                } else if (selectedLanguage == null || isFavoritesFilter) {
                    val availableLanguages = Provider.providers.keys.map { it.language }.distinct()
                    availableLanguages.forEach { lang ->
                        if (lang != "pl") {
                            val tmdbName = "TMDb (${getLanguageDisplayName(lang)})"
                            if (!isFavoritesFilter || favorites.contains(tmdbName)) {
                                providers.add(TmdbProvider(lang))
                            }
                        }
                    }
                } else if (selectedLanguage != "pl") {
                    providers.add(TmdbProvider(selectedLanguage))
                }

                val originalModels = providers.map {
                    val name = if (it is TmdbProvider) {
                        "TMDb (${getLanguageDisplayName(it.language)})"
                    } else {
                        it.name
                    }
                    ModelProvider(
                        name = name,
                        logo = it.logo,
                        language = it.language,
                        provider = it,
                        isFavorite = favorites.contains(name),
                        origin = ModelProvider.Origin.ORIGINAL,
                        endpointHealthy = !cineMode || !com.streamflixreborn.streamflix.providers.TvEngineGroupPolicy.isVariant(it.name) ||
                            ProviderEndpointRegistry.hasVerifiedCatalogue(it.name),
                    )
                }.sortedWith(
                    compareBy<ModelProvider> { it.provider is TmdbProvider }
                        .thenBy { it.name.lowercase(Locale.ROOT) }
                )

                val remoteModels = (if (com.streamflixreborn.streamflix.providers.TvProviderProfile.supported) emptyList() else remoteEntries).filter { it.engineName != AdaptiveCinemaProvider.name || (it.healthy && AdaptiveCinemaProvider.ready(it.url)) }
                    .filter { entry ->
                        !isFavoritesFilter && (selectedLanguage == null || entry.language == selectedLanguage)
                    }
                    .mapNotNull { entry ->
                        val engine = Provider.providers.keys.firstOrNull { it.name == entry.engineName }
                            ?: return@mapNotNull null
                        ModelProvider(
                            name = if (entry.healthy) entry.displayName else if (engine is com.streamflixreborn.streamflix.providers.EuroBase) entry.displayName + " · riprova" else "${entry.displayName} · non disponibile",
                            logo = entry.logo ?: engine.logo,
                            language = entry.language,
                            provider = engine,
                            origin = ModelProvider.Origin.PASTEBIN,
                            endpointOverride = entry.url,
                            endpointHealthy = entry.healthy,
                        )
                    }
                    .sortedBy { it.name.lowercase(Locale.ROOT) }

                val items = buildList<AppAdapter.Item> {
                    if (originalModels.isNotEmpty()) {
                        add(ProviderSectionHeader(if (com.streamflixreborn.streamflix.providers.TvProviderProfile.current() == com.streamflixreborn.streamflix.providers.TvEngineGroupPolicy.Mode.CINESEARCH) "Provider CineSearch" else "Provider originali"))
                        addAll(originalModels)
                    }
                    if (remoteModels.isNotEmpty()) {
                        add(ProviderSectionHeader("Provider Pastebin"))
                        addAll(remoteModels)
                    }
                }

                return State.SuccessLoading(items)
            }
            val cached = ProviderEndpointRegistry.cachedRemoteEntries()
            _state.emit(render(cached))
            val fresh = ProviderEndpointRegistry.refreshIfNeeded(Provider.registryProviders.keys)
            _state.emit(render(fresh))
        } catch (e: Exception) {
            Log.e("ProvidersViewModel", "getProviders: ", e)
            if (_state.value !is State.SuccessLoading) _state.emit(State.FailedLoading(e))
        }
    }

    private fun getLanguageDisplayName(languageCode: String): String =
        Locale.forLanguageTag(languageCode).displayLanguage
}
