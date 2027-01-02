package com.streamflixreborn.streamflix.fragments.search

import android.content.Context
import com.streamflixreborn.streamflix.providers.AdvancedSearchFilters

internal data class SavedSearchFilterState(
    val query: String = "",
    val globalSearch: Boolean = true,
    val type: AdvancedSearchFilters.ContentType = AdvancedSearchFilters.ContentType.ALL,
    val italian: AdvancedSearchFilters.ItalianFilter = AdvancedSearchFilters.ItalianFilter.YES,
    val year: Int? = null,
    val fromYear: Int? = null,
    val toYear: Int? = null,
    val genre: AdvancedSearchFilters.GenreFilter = AdvancedSearchFilters.GenreFilter.ALL,
    val sort: AdvancedSearchFilters.SortFilter = AdvancedSearchFilters.SortFilter.POPULARITY,
    val platform: AdvancedSearchFilters.PlatformFilter = AdvancedSearchFilters.PlatformFilter.ALL,
    val country: AdvancedSearchFilters.CountryFilter = AdvancedSearchFilters.CountryFilter.ALL,
    val collection: AdvancedSearchFilters.CollectionFilter = AdvancedSearchFilters.CollectionFilter.ALL,
    val genres: Set<AdvancedSearchFilters.GenreFilter> = emptySet(),
    val actorId: String? = null,
    val actorName: String = "",
    val directorId: String? = null,
    val directorName: String = "",
)

internal object SearchFilterPersistence {
    private const val PREFS = "verlezza_search_filters_v1"

    // Shared across providers. Resetting filters must never clear the query.
    private const val TEXT_PREFS = "vision_search_text_v1"

    fun saveText(context: Context, text: String) {
        context.getSharedPreferences(TEXT_PREFS, Context.MODE_PRIVATE)
            .edit().putString("query", text).apply()
    }

    fun readText(context: Context): String {
        val stored = context.getSharedPreferences(TEXT_PREFS, Context.MODE_PRIVATE)
        stored.getString("query", null)?.let { return it }
        val legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("query", "").orEmpty()
        saveText(context, legacy)
        return legacy
    }

    fun load(context: Context): SavedSearchFilterState {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun <T : Enum<T>> enumValue(key: String, values: Array<T>, fallback: T): T {
            val raw = p.getString(key, null) ?: return fallback
            return values.firstOrNull { it.name == raw } ?: fallback
        }
        fun optionalInt(key: String): Int? = if (p.contains(key)) p.getInt(key, 0) else null
        fun optionalString(key: String): String? = p.getString(key, null)?.takeIf { it.isNotBlank() }
        return SavedSearchFilterState(
            query = readText(context),
            globalSearch = p.getBoolean("global", true),
            type = enumValue("type", AdvancedSearchFilters.ContentType.values(), AdvancedSearchFilters.ContentType.ALL),
            italian = enumValue("italian_choice_v3", AdvancedSearchFilters.ItalianFilter.values(), AdvancedSearchFilters.ItalianFilter.YES),
            year = optionalInt("year"),
            fromYear = optionalInt("from_year"),
            toYear = optionalInt("to_year"),
            genre = enumValue("genre", AdvancedSearchFilters.GenreFilter.values(), AdvancedSearchFilters.GenreFilter.ALL),
            sort = enumValue("sort", AdvancedSearchFilters.SortFilter.values(), AdvancedSearchFilters.SortFilter.POPULARITY),
            platform = enumValue("platform", AdvancedSearchFilters.PlatformFilter.values(), AdvancedSearchFilters.PlatformFilter.ALL),
            country = enumValue("country", AdvancedSearchFilters.CountryFilter.values(), AdvancedSearchFilters.CountryFilter.ALL),
            collection = enumValue("collection", AdvancedSearchFilters.CollectionFilter.values(), AdvancedSearchFilters.CollectionFilter.ALL),
            genres = p.getStringSet("genres", emptySet()).orEmpty().mapNotNull { name ->
                AdvancedSearchFilters.GenreFilter.entries.firstOrNull { it.name == name && it != AdvancedSearchFilters.GenreFilter.ALL }
            }.toSet(),
            actorId = optionalString("actor_id"),
            actorName = p.getString("actor_name", "").orEmpty(),
            directorId = optionalString("director_id"),
            directorName = p.getString("director_name", "").orEmpty(),
        )
    }

    fun save(context: Context, state: SavedSearchFilterState) {
        val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        e.remove("query")
        e.putBoolean("global", state.globalSearch)
        e.putString("type", state.type.name)
        e.putString("italian_choice_v3", state.italian.name)
        e.putString("italian_choice_v2", state.italian.name)
        e.putString("italian", state.italian.name)
        e.putString("genre", state.genre.name)
        e.putString("sort", state.sort.name)
        e.putString("platform", state.platform.name)
        e.putString("country", state.country.name)
        e.putString("collection", state.collection.name)
        e.putStringSet("genres", state.genres.map { it.name }.toSet())
        if (state.year == null) e.remove("year") else e.putInt("year", state.year)
        if (state.fromYear == null) e.remove("from_year") else e.putInt("from_year", state.fromYear)
        if (state.toYear == null) e.remove("to_year") else e.putInt("to_year", state.toYear)
        if (state.actorId.isNullOrBlank()) e.remove("actor_id") else e.putString("actor_id", state.actorId)
        e.putString("actor_name", state.actorName)
        if (state.directorId.isNullOrBlank()) e.remove("director_id") else e.putString("director_id", state.directorId)
        e.putString("director_name", state.directorName)
        e.apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
