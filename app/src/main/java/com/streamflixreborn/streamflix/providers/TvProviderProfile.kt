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
}
