package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.utils.TMDb3
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal object Lab192MetadataPolicy {
    fun platformIds(raw: String?): Set<Int>? =
        raw?.split('|', ',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet()

    fun matches(country: String?, countries: List<String>?, ids: Set<Int>?,
                watch: TMDb3.WatchProviderResult?): Boolean {
        if (country != null && countries.orEmpty().none { it.equals(country, true) }) return false
        if (ids == null) return true
        val region = watch?.results?.get("IT") ?: return false
        // Gson can leave either array null when the JSON omits that offer type.
        return region.flatrate.orEmpty().any { it.providerId in ids } ||
            region.buy.orEmpty().any { it.providerId in ids }
    }

    suspend fun <T : Any> retainVerified(items: List<T>, gate: Semaphore,
                                        check: suspend (T) -> Boolean): List<T> = coroutineScope {
        items.map { item ->
            async {
                gate.withPermit {
                    try {
                        withTimeoutOrNull(7_000L) { if (check(item)) item else null }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }
}
