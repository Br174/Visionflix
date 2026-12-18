package com.streamflixreborn.streamflix.fragments.search

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import com.streamflixreborn.streamflix.providers.AdvancedSearchFilters
import com.streamflixreborn.streamflix.providers.Lab172NativeYearPolicy

class Lab191SearchPolicyTest {
    @Test fun emptyCategoryFallsBack() = runBlocking {
        assertNull(Lab191SearchPolicy.categoryOrFallback { emptyList<String>() })
        assertEquals(listOf(1), Lab191SearchPolicy.categoryOrFallback { listOf(1) })
    }

    @Test fun slowSeriesKeepsMovie() = runBlocking {
        val movies = async { Lab191SearchPolicy.browse { listOf(7) } }
        val series = async { Lab191SearchPolicy.browse<Int> { delay(10_000); listOf(2) } }
        assertEquals(listOf(7), movies.await() + series.await())
    }

    @Test fun cancelledSearchStaysCancelled() {
        try {
            runBlocking { Lab191SearchPolicy.browse<Int> { throw CancellationException("stop") } }
            fail("Cancellation swallowed")
        } catch (_: CancellationException) { }
    }

    @Test fun animeNeedsMetadata() {
        assertTrue(Lab182SourceMatchPolicy.requiresMetadata(
            AdvancedSearchFilters(type = AdvancedSearchFilters.ContentType.ANIME)))
    }

    @Test fun printedYearSeparatesRemakes() {
        val year = Lab172NativeYearPolicy.fromTitle("Film (1980) [HD]")
        assertTrue(Lab172NativeYearPolicy.matchesRange(year, null, 1980, 1989))
        assertFalse(Lab182SourceMatchPolicy.matchesTypedTitle("movie|film|$year", "movie|film|2020", "movie|film|2020"))
    }
}
