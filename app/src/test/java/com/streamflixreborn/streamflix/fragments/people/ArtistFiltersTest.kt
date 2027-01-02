package com.streamflixreborn.streamflix.fragments.people

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import org.junit.Assert.*
import org.junit.Test

class ArtistFiltersTest {
    @Test fun backPreservesOrderAndImagesAcrossPartialUpdates() {
        val wall = ArtistWall()
        val a = Movie(id="1",title="Film",poster="coverA")
        val b = TvShow(id="1",title="Serie",poster="coverB")
        val c = Movie(id="2",title="Altro",poster="coverC")
        wall.reconcile(listOf(a,b))
        repeat(100) {
            val result = wall.reconcile(listOf(b.copy(poster=null),c))
            assertEquals(listOf("m:1","s:1","m:2"), result.map { it.artistKey() })
            assertEquals(listOf("coverA","coverB","coverC"),result.map { it.artistPoster })
        }
        assertEquals(3,wall.reconcile(emptyList()).size)
        wall.reset()
        assertEquals(listOf("s:1"),wall.reconcile(listOf(b)).map { it.artistKey() })
    }

    @Test fun noBillingGuess() {
        assertFalse(ArtistRole.SUPPORT in ArtistList.cast("John"))
        assertFalse(ArtistRole.SUPPORT in ArtistList.cast("Special appearance"))
        assertTrue(ArtistRole.SUPPORT in ArtistList.cast("John (supporting role)"))
        assertTrue(ArtistRole.SUPPORT in ArtistList.cast("Comparsa"))
    }
    @Test fun billingAndFrequencyDoNotDetermineRole() {
        val t = TvShow(id="2",title="Serie")
        val c = ArtistCredit(ArtistList.cast("John"),order=0,tmdb=2)
        fun check(credit: ArtistCredit, r: ArtistRole, facts: FilmFacts = FilmFacts()) =
            ArtistList.select(listOf(t),mapOf("s:2" to credit),r,ArtistSort.NEW, facts=facts).size
        assertEquals(0, check(c,ArtistRole.LEAD))
        assertEquals(1, check(c,ArtistRole.LEAD,FilmFacts(leads=setOf("s2"))))
        assertEquals(1, check(c,ArtistRole.SUPPORT,FilmFacts(support=setOf("s2"))))
        assertEquals(0, check(c.copy(genres=setOf(99)),ArtistRole.SUPPORT,FilmFacts(support=setOf("s2"))))
        assertEquals(0, check(c.copy(genres=setOf(99)),ArtistRole.LEAD,FilmFacts(leads=setOf("s2"))))
        assertEquals(1, check(c.copy(roles=ArtistList.cast("John (protagonista)")),ArtistRole.LEAD))
        assertEquals(0, check(c,ArtistRole.LEAD,FilmFacts(leads=setOf("s2"),support=setOf("s2"))))
    }

    @Test fun filmSeriesAndCombined() {
        val m = Movie(id="1", title="Film")
        val t = TvShow(id="1",title="Serie")
        val c = ArtistCredit(ArtistList.cast("Cameo"),genres=setOf(16),tmdb=1)
        val credits = mapOf("m:1" to c, "s:1" to c)
        val items = listOf(m,t)
        assertEquals(listOf(m,t), ArtistList.select(items,credits,ArtistRole.SUPPORT,ArtistSort.IMPORTANT))
        assertEquals(listOf(t), ArtistList.select(items,credits,ArtistRole.ACT,ArtistSort.AWARDS,
            ArtistKind.ANIMATION,FilmFacts(awards=setOf("s1"))))
        assertTrue(ArtistList.select(items,credits,ArtistRole.ALL,ArtistSort.NEW,ArtistKind.FOREIGN).isEmpty())
    }
}
