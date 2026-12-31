package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.providers.AdvancedSearchFilters.GenreFilter
import com.streamflixreborn.streamflix.providers.Lab172NativeYearPolicy
import org.junit.Assert.*
import org.junit.Test

class CombinedSearchRegressionTest {
    private val policy = Lab173TvCombinedFilterPolicy

    @Test fun intersectYearAndPeriod() {
        assertTrue(policy.compatibleYears(2024, 2024, 2026))
        assertTrue(policy.compatibleYears(2026, 2024, 2026))
        assertFalse(policy.compatibleYears(2023, 2024, null))
        assertFalse(policy.compatibleYears(2027, null, 2026))
        assertFalse(policy.compatibleYears(null, 2026, 2024))
        assertFalse(Lab172NativeYearPolicy.matchesRange("2025", 2024, 2024, 2026))
        assertTrue(Lab172NativeYearPolicy.matchesRange("2024-01-01", 2024, 2024, 2026))
    }

    @Test fun submittedSelectionDoesNotChangeWhenPickerIsEdited() {
        val picks = linkedSetOf(GenreFilter.ANIMATION)
        val sent = policy.effectiveMultiGenres(GenreFilter.ALL, picks)
        picks.clear()
        assertEquals(setOf(GenreFilter.ANIMATION), sent)
    }

    @Test fun singleGenreOverridesOldSelection() {
        assertTrue(policy.effectiveMultiGenres(GenreFilter.ANIMATION, setOf(GenreFilter.ANIMATION)).isEmpty())
    }
}
