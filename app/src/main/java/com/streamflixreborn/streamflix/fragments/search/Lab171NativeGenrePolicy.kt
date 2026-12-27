package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.providers.AdvancedSearchFilters

/**
 * Native genre routing: use Streamflix provider categories, NOT the missing
 * genres field on thin title/poster cards. A genre route is proof of category.
 */
internal object Lab171NativeGenrePolicy {
    fun matchingNativeIds(
        available: List<Genre>,
        requested: Set<AdvancedSearchFilters.GenreFilter>,
    ): List<String> {
        // A partial native category list cannot stand in for all selected
        // genres. Use the existing normal catalogue + metadata path instead.
        if (requested.any { wanted ->
                available.none { it.id.isNotBlank() &&
                    Lab164SearchMatchPolicy.localGenreMatches(it.name, wanted) }
            }) return emptyList()
        return available.asSequence()
        .filter { genre ->
            requested.any { wanted ->
                Lab164SearchMatchPolicy.localGenreMatches(genre.name, wanted)
            }
        }
        .map { it.id.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .toList()
    }
}

