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
    @Test fun failedNativeCategoryUsesNormalCatalogue() = runBlocking {
        assertNull(Lab191SearchPolicy.categoryOrFallback<Int> { throw java.io.IOException("category unavailable") })
    }
    @Test fun cancellationStillPropagates() {
        try {
            runBlocking { Lab191SearchPolicy.categoryOrFallback<Int> { throw CancellationException("stop") } }
            fail("Cancellation swallowed")
        } catch (_: CancellationException) {}
    }
    @Test fun failedMetadataPageKeepsSuccessfulPage() = runBlocking {
        val pages: List<suspend () -> List<Int>> = listOf(
            { listOf(11, 12) }, { throw java.io.IOException("page unavailable") }, { listOf(13) })
        assertEquals(listOf(11, 12, 13), Lab191SearchPolicy.metadataPages(pages))
    }
    @Test fun allFailedMetadataPagesPropagateError() {
        try {
            runBlocking { Lab191SearchPolicy.metadataPages<Int>(listOf({ throw java.io.IOException("auth failure") })) }
            fail("Failure hidden")
        } catch (e: java.io.IOException) { assertEquals("auth failure", e.message) }
    }
    @Test fun textVariantsPreserveTitleAndDoNotSearchIndividualWords() {
        assertEquals(listOf("film La vita è bella", "La vita è bella"), Lab164SearchMatchPolicy.queryVariants("  film La vita è bella "))
        assertEquals(listOf("Inside Out"), Lab164SearchMatchPolicy.queryVariants("Inside Out"))
        assertEquals(listOf("Natale in Italia", "Christmas in Italia"), Lab164SearchMatchPolicy.queryVariants("Natale in Italia"))
    }
}

