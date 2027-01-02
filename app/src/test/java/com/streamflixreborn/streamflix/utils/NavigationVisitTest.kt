package com.streamflixreborn.streamflix.utils

import org.junit.Assert.*
import org.junit.Test

class NavigationVisitTest {
    @Test fun repeatedPagesRemainIndependentUntilPopped() {
        class Visit(val artist: String)
        val visits = List(250) { Visit("same artist") }
        val memory = VisitMemory<Visit, Int>()
        visits.forEachIndexed { index, visit -> memory[visit] = index }
        for (index in visits.indices.reversed()) {
            assertEquals(index, memory[visits[index]])
            memory.remove(visits[index])
            assertFalse(memory.containsKey(visits[index]))
        }
    }

    @Test fun movedPosterCanBeRestoredAfterAsyncReload() {
        val ids = listOf(20L, 30L, 10L)
        assertNull(TvPosterPositionPolicy.restoreIndex(10L, 0, true, 0) { ids[it] })
        assertNull(TvPosterPositionPolicy.restoreIndex(10L, 0, true, 2) { ids[it] })
        assertEquals(2, TvPosterPositionPolicy.restoreIndex(10L, 0, true, 3) { ids[it] })
    }
}
