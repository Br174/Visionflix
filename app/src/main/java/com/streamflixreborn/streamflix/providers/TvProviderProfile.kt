package com.streamflixreborn.streamflix.providers

import android.content.Context
import com.streamflixreborn.streamflix.BuildConfig
import com.streamflixreborn.streamflix.StreamFlixApp

internal object TvProviderProfile {
    private const val KEY = "TV_ENGINE_MODE"
    fun prefs(context: Context) = context.applicationContext.getSharedPreferences(
        BuildConfig.APPLICATION_ID + ".tv_engine_profile", Context.MODE_PRIVATE)
    fun current(): TvEngineGroupPolicy.Mode {
        if (BuildConfig.APP_LAYOUT != "tv") return TvEngineGroupPolicy.Mode.ORIGINAL
        return runCatching { TvEngineGroupPolicy.mode(true,prefs(StreamFlixApp.instance).getString(KEY, null)) }
            .getOrDefault(TvEngineGroupPolicy.Mode.ORIGINAL)
    }
    fun select(context: Context, mode: TvEngineGroupPolicy.Mode): Boolean =
        BuildConfig.APP_LAYOUT == "tv" && prefs(context).edit().putString(KEY,mode.name).commit()
    fun remember(context: Context, mode: TvEngineGroupPolicy.Mode, provider: String?) {
        prefs(context).edit().putString("provider_" + mode.name,provider).apply()
    }
    fun remembered(context: Context, mode: TvEngineGroupPolicy.Mode): String? =
        prefs(context).getString("provider_" + mode.name,null)
    fun rememberLanguage(context: Context, mode: TvEngineGroupPolicy.Mode, language: String?) {
        prefs(context).edit().putString("language_" + mode.name,language ?: "it").apply()
    }
    fun rememberedLanguage(context: Context, mode: TvEngineGroupPolicy.Mode): String =
        prefs(context).getString("language_" + mode.name,"it") ?: "it"
    /** Shared entry point for the TV preference and actual Android regression tests. */
    fun switchProfile(context: Context, target: TvEngineGroupPolicy.Mode): Boolean {
        if (BuildConfig.APP_LAYOUT != "tv") return false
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
        preferences.providerLanguage = if (target == TvEngineGroupPolicy.Mode.CINESEARCH) "it"
            else rememberedLanguage(context,target)
        Provider.allProviders.keys.filterIsInstance<EndpointManagedProvider>().forEach {
            runCatching { if (it is StreamingCommunityProvider) it.resetProfileService() else it.onEndpointSelectionChanged() }
        }
        preferences.currentProvider = restored
        return true
    }
}
