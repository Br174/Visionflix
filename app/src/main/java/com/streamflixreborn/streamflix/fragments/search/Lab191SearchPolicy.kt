package com.streamflixreborn.streamflix.fragments.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal object Lab191SearchPolicy {
    // Leave time in the eight-second provider window for ordinary browsing.
    suspend fun <T> categoryOrFallback(load: suspend () -> List<T>?): List<T>? =
        withTimeoutOrNull(2_500L) { load()?.takeIf { it.isNotEmpty() } }

    // One slow or unsupported media type must not discard the sibling's results.
    suspend fun <T> browse(load: suspend () -> List<T>): List<T> = try {
        withTimeoutOrNull(5_000L) { load() }.orEmpty()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        emptyList()
    }
}
