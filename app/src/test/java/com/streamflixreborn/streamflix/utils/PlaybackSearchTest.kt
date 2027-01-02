package com.streamflixreborn.streamflix.utils

import com.streamflixreborn.streamflix.fragments.search.TitleQuery
import com.streamflixreborn.streamflix.models.WatchItem.WatchHistory
import org.junit.Assert.*
import org.junit.Test

class PlaybackSearchTest {
    @Test fun exactPositionAndCompletion() {
        assertEquals(0L,ResumePoint.position(null))
        assertEquals(1250L,ResumePoint.position(WatchHistory(1,1250,100000)))
        assertEquals(95000L,ResumePoint.position(WatchHistory(1,95000,100000)))
        assertEquals(0L,ResumePoint.position(WatchHistory(1,100000,100000)))
    }
    @Test fun crossProviderOnlyWithVerifiedId() {
        val a = ResumePoint.keys("A","1","tt1234567")
        val b = ResumePoint.keys("B","2","tt1234567")
        assertEquals(1,a.intersect(b.toSet()).size)
        assertTrue(ResumePoint.keys("A","1",null).intersect(ResumePoint.keys("B","1",null).toSet()).isEmpty())
    }
    @Test fun seasonsAndEpisodesStaySeparate() {
        val a = ResumePoint.keys("A","1","tt1234567",1,1)
        assertTrue(a.intersect(ResumePoint.keys("A","1","tt1234567",1,2).toSet()).isEmpty())
        assertTrue(a.intersect(ResumePoint.keys("A","1","tt1234567",2,1).toSet()).isEmpty())
    }
    @Test fun literalTitleSearch() {
        assertTrue(TitleQuery.matches("L’amica geniale","l'amica"))
        assertTrue(TitleQuery.matches("Città di notte","CITTA"))
        assertTrue(TitleQuery.matches("Spider-Man","spiderman"))
        assertTrue(TitleQuery.matches("Pianeta Terra","neta ter"))
        assertFalse(TitleQuery.matches("Terra","..."))
    }
}
