package com.streamflixreborn.streamflix.fragments.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal object Lab191SearchPolicy {
    // Leave time in the eight-second provider window for ordinary browsing.
    suspend fun <T> categoryOrFallback(load: suspend () -> List<T>?): List<T>? =
        try {
            withTimeoutOrNull(2_500L) { load()?.takeIf { it.isNotEmpty() } }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            null
        }

    // One failed metadata page must not cancel all other pages. If none
    // succeeds, preserve the real service error rather than showing no results.
    suspend fun <T> metadataPages(loaders: List<suspend () -> List<T>>): List<T> = coroutineScope {
        if (loaders.isEmpty()) return@coroutineScope emptyList()
        val completed = loaders.map { load ->
            async {
                try { Result.success(load()) }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) { Result.failure(failure) }
            }
        }.awaitAll()
        if (completed.none { it.isSuccess }) throw completed.first().exceptionOrNull()!!
        completed.flatMap { it.getOrNull().orEmpty() }
    }

    // One slow or unsupported media type must not discard the sibling's results.
    suspend fun <T> browse(load: suspend () -> List<T>): List<T> = try {
        withTimeoutOrNull(5_000L) { load() }.orEmpty()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        emptyList()
    }
}

