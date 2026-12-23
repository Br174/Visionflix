package com.streamflixreborn.streamflix.trailers

import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/** Treat recoverable Android binary incompatibilities as a failed preview, not a fatal app error. */
internal object NativeTrailerSafety {
    /** Resolve the ordered, already validated candidate identities; null is a miss, not success. */
    suspend fun <T : Any> firstPlayable(candidates: List<String>, resolve: suspend (String) -> T?): T? {
        for (candidate in candidates) {
            resolve(candidate)?.let { return it }
        }
        return null
    }

    inline fun <T> recover(onFailure: (Throwable) -> Unit = {}, block: () -> T): T? {
        return try {
            block()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: LinkageError) {
            onFailure(error)
            null
        } catch (error: Exception) {
            onFailure(error)
            null
        }
    }
}

/** Short lived and memory-only: never persist transient playback URLs. */
internal class NativeTrailerMemoryCache<T : Any>(
    private val clock: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
    private val ttlMs: Long = 120000L,
    private val capacity: Int = 24,
) {
    private data class Entry<T : Any>(val value: T, val timestamp: Long)
    private val entries = LinkedHashMap<String, Entry<T>>(capacity, 0.75f, true)
    @Synchronized fun get(page: String): T? {
        val entry = entries[page] ?: return null
        val age = clock() - entry.timestamp
        if (age < 0 || age >= ttlMs) { entries.remove(page); return null }
        return entry.value
    }
    @Synchronized fun put(page: String, value: T) {
        entries[page] = Entry(value, clock())
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }
    @Synchronized fun remove(page: String) { entries.remove(page) }
}
