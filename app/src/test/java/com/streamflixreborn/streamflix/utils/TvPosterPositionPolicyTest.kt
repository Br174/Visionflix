package com.streamflixreborn.streamflix.utils

import org.junit.Assert.*
import org.junit.Test

class TvPosterPositionPolicyTest {
    @Test fun resolvesOriginalPosterEvenIfPositionChanged() {
        val reordered = listOf(15L, 3L, 9L)
        assertEquals(2, TvPosterPositionPolicy.restoreIndex(9L, 0, true, reordered.size, reordered::get)!!)
    }
    @Test fun waitsForDataAndNeverRestoresWrongItem() {
        assertNull(TvPosterPositionPolicy.restoreIndex(9L, 0, true, 0) { 0L })
        assertNull(TvPosterPositionPolicy.restoreIndex(9L, 0, true, 2) { it.toLong() })
    }
    @Test fun validatesPositionWhenAdapterHasNoStableIds() {
        assertEquals(2, TvPosterPositionPolicy.restoreIndex(-1L, 2, false, 4) { 0L }!!)
        assertNull(TvPosterPositionPolicy.restoreIndex(-1L, 8, false, 4) { 0L })
    }
}
