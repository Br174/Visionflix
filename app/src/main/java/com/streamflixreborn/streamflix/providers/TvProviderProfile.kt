package com.streamflixreborn.streamflix.providers

import android.content.Context
import com.streamflixreborn.streamflix.BuildConfig
import com.streamflixreborn.streamflix.StreamFlixApp

internal object TvProviderProfile {
    fun supportsLayout(layout: String) = layout == "tv" || layout == "mobile"
    val supported get() = supportsLayout(BuildConfig.APP_LAYOUT)
    private const val KEY = "TV_ENGINE_MODE"
    fun prefs(context: Context) = context.applicationContext.getSharedPreferences(
        BuildConfig.APPLICATION_ID + ".tv_engine_profile", Context.MODE_PRIVATE)
    fun current(): TvEngineGroupPolicy.Mode {
        if (!supported) return TvEngineGroupPolicy.Mode.ORIGINAL
        return runCatching { TvEngineGroupPolicy.mode(true,prefs(StreamFlixApp.instance).getString(KEY, null)) }
            .getOrDefault(TvEngineGroupPolicy.Mode.ORIGINAL)
    }
    fun select(context: Context, mode: TvEngineGroupPolicy.Mode): Boolean =
        supported && prefs(context).edit().putString(KEY,mode.name).commit()
    fun remember(context: Context, mode: TvEngineGroupPolicy.Mode, provider: String?) {
        prefs(context).edit().putString("provider_" + mode.name,provider).apply()
    }
    fun remembered(context: Context, mode: TvEngineGroupPolicy.Mode): String? =
        prefs(context).getString("provider_" + mode.name,null)
    fun rememberLanguage(context: Context, mode: TvEngineGroupPolicy.Mode, language: String?) {
        prefs(context).edit().putString("language_" + mode.name,language ?: "__all__").apply()
    }
    fun rememberedLanguage(context: Context, mode: TvEngineGroupPolicy.Mode): String? =
        prefs(context).getString("language_" + mode.name,
            if (mode == TvEngineGroupPolicy.Mode.CINESEARCH) "__all__" else "it")?.takeUnless { it == "__all__" }
    /** Migrate an already-selected CineSearch profile once; later user filters are respected. */
    fun prepareCatalogueLanguage(context: Context) {
        if (current() == TvEngineGroupPolicy.Mode.CINESEARCH &&
            !prefs(context).getBoolean("cine_all_languages_migrated", false)) {
            com.streamflixreborn.streamflix.utils.UserPreferences.providerLanguage = null
            prefs(context).edit().putBoolean("cine_all_languages_migrated", true).apply()
        }
    }
    /** Shared entry point for the TV preference and actual Android regression tests. */
    fun switchProfile(context: Context, target: TvEngineGroupPolicy.Mode): Boolean {
        if (!supported) return false
        val oldMode = current()
        if (oldMode == target) return true
        val preferences = com.streamflixreborn.streamflix.utils.UserPreferences
        val previous = preferences.currentProvider
        remember(context,oldMode,previous?.name)
        rememberLanguage(context,oldMode,preferences.providerLanguage)
        if (!select(context,target)) return false
        val saved = remembered(context,target)
        val restored = if (saved?.startsWith("TMDb (") == true && saved.endsWith(")")) {
            val language = saved.substringAfter("TMDb (").substringBefore(")")
            TmdbProvider(if (target == TvEngineGroupPolicy.Mode.CINESEARCH) "it" else language)
        } else Provider.providers.keys.firstOrNull { it.name == saved }
            ?: Provider.providers.keys.firstOrNull { it.name == previous?.name }
            ?: TmdbProvider("it")
        // Start the CineSearch list with all actual catalogues; the user can still choose Italiano.
        preferences.providerLanguage = rememberedLanguage(context,target)
        prepareCatalogueLanguage(context)
        Provider.allProviders.keys.filterIsInstance<EndpointManagedProvider>().forEach {
            runCatching { if (it is StreamingCommunityProvider) it.resetProfileService() else it.onEndpointSelectionChanged() }
        }
        preferences.currentProvider = restored
        return true
    }
}
