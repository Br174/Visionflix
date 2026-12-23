package com.streamflixreborn.streamflix.trailers

import org.junit.Assert.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.concurrent.CancellationException

class Lab217NativeTrailerSafetyTest {
    @Test fun nativePreparationTriesNextCandidateAndStopsAtFirstSuccess() = runBlocking {
        val attempts = mutableListOf<String>()
        val selected = NativeTrailerSafety.firstPlayable(listOf("first", "second", "third")) {
            attempts.add(it)
            if (it == "second") "resolved" else null
        }
        assertEquals("resolved", selected)
        assertEquals(listOf("first", "second"), attempts)
    }

    @Test fun nativePreparationEmptyAndUnavailableRemainExplicitMisses() = runBlocking {
        assertNull(NativeTrailerSafety.firstPlayable<String>(emptyList()) { error("unexpected lookup") })
        assertNull(NativeTrailerSafety.firstPlayable<String>(listOf("id")) { null })
    }

    @Test fun linkageErrorDoesNotCrashPreview() {
        var error: Throwable? = null
        assertNull(NativeTrailerSafety.recover({ error = it }) {
            throw NoSuchMethodError("Android URLDecoder overload")
        })
        assertTrue(error is NoSuchMethodError)
    }

    @Test fun missingClassAndPlaybackFailureRecoverWithoutThrowing() {
        assertNull(NativeTrailerSafety.recover { throw NoClassDefFoundError("missing") })
        assertNull(NativeTrailerSafety.recover { throw IllegalStateException("surface released") })
        assertEquals("ok", NativeTrailerSafety.recover { "ok" })
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotSwallowed() {
        NativeTrailerSafety.recover { throw CancellationException("focus changed") }
    }

    @Test(expected = OutOfMemoryError::class)
    fun fatalVmErrorIsNotHidden() {
        NativeTrailerSafety.recover { throw OutOfMemoryError("test") }
    }

    @Test fun shortMemoryCacheExpiresAndEvicts() {
        var now = 100L
        val cache = NativeTrailerMemoryCache({ now }, ttlMs = 20, capacity = 2)
        cache.put("a","first")
        cache.put("b","second")
        assertEquals("first",cache.get("a"))
        cache.put("c","third")
        assertNull(cache.get("b"))
        now += 20
        assertNull(cache.get("a"))
        assertNull(cache.get("c"))
        cache.put("d","fourth")
        cache.remove("d")
        assertNull(cache.get("d"))
    }
}
